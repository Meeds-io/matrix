/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2025 Meeds Association contact@meeds.io
 *
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3 of the License, or (at your option) any later version.
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA 02110-1301, USA.
 */
package io.meeds.chat.listeners;

import io.meeds.chat.model.Room;
import jakarta.annotation.PostConstruct;
import org.apache.commons.lang3.StringUtils;
import io.meeds.chat.service.MatrixAgentPusherService;
import io.meeds.chat.service.MatrixService;
import org.exoplatform.commons.utils.ListAccess;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserEventListener;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;

import static io.meeds.chat.service.utils.MatrixConstants.*;

@Component
public class MatrixUserListener extends UserEventListener {

  private static final Log    LOG = ExoLogger.getLogger(MatrixUserListener.class);

  /** Bound of each call that creates the account of a user who is enabled. */
  private static final Duration ACCOUNT_CREATION_TIMEOUT = Duration.ofSeconds(10);

  @Autowired
  private IdentityManager     identityManager;

  @Autowired
  private MatrixService       matrixService;

  @Autowired
  private OrganizationService organizationService;

  @Autowired
  private SpaceService        spaceService;

  @Autowired
  private MatrixAgentPusherService agentPusherService;

  @PostConstruct
  public void init() {
    this.organizationService.getUserHandler().addUserEventListener(this);
  }

  @Override
  public void postSave(User user, boolean isNew) throws Exception {
    if (!matrixService.isServiceEnabled()) {
      return;
    }
    String matrixUserAdmin = PropertyManager.getProperty(MATRIX_ADMIN_USERNAME);
    if (matrixUserAdmin.equals(user.getUserName()) || !matrixService.isChatUser(user.getUserName())) {
      return;
    }
    // no account is saved for a user who is stored as disabled
    User storedUser = organizationService.getUserHandler().findUserByName(user.getUserName(), UserStatus.ANY);
    if (storedUser != null && !storedUser.isEnabled()) {
      return;
    }
    try {
      Identity userIdentity = identityManager.getOrCreateUserIdentity(user.getUserName());
      matrixService.saveUserAccount(userIdentity, isNew);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      LOG.error("Can not create the user {} on Matrix", user.getUserName(), ie);
    } catch (Exception e) {
      LOG.error("Can not create the user {} on Matrix", user.getUserName(), e);
    }
  }

  @Override
  public void postSetEnabled(User user) throws Exception {
    boolean serverAvailable = matrixService.isServiceAvailable();
    if (serverAvailable && StringUtils.equals(PropertyManager.getProperty(MATRIX_ADMIN_USERNAME), user.getUserName())) {
      LOG.warn("Could not set enable the Matrix admin user");
      return;
    }
    if (!user.isEnabled()) {
      closeChatAccount(user.getUserName());
      return;
    }
    if (!serverAvailable) {
      reportMissedEnabling(user.getUserName());
      return;
    }
    Identity userIdentity = identityManager.getOrCreateUserIdentity(user.getUserName());
    if (userIdentity != null) {

      Profile userProfile = identityManager.getProfile(userIdentity);
      String matrixUserId = (String) userProfile.getProperty(USER_MATRIX_ID);
      try {
        if (StringUtils.isNotBlank(matrixUserId)) {
          // with the chat turned off too, as for the closing
          matrixService.saveUserAccount(userIdentity, false, true, user.isEnabled());
        } else if (matrixService.isServiceEnabled() && matrixService.isChatUser(user.getUserName())) {
          // no account yet: it is created here, as at a save
          matrixService.createUserAccount(userIdentity, ACCOUNT_CREATION_TIMEOUT);
          matrixUserId = matrixService.getMatrixIdForUser(user.getUserName());
        } else {
          return;
        }
        if (StringUtils.isNotBlank(matrixUserId)) {
          joinRoomsOfSpaces(user.getUserName(), matrixUserId);
        }
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
        LOG.error("Can not create the user {} on Matrix", user.getUserName(), ie);
      } catch (Exception e) {
        LOG.error("Can not create the user {} on Matrix", user.getUserName(), e);
      }
      // an enabled digital worker gets its pusher without waiting for the scheduled job
      agentPusherService.enqueueIfDesired(user.getUserName());
    }
  }

  /**
   * Logs an enabling the chat server isn't available for, of a user who has a
   * chat account or would get one. The chat administrator's, and any on a
   * platform with no chat server configured, is not logged.
   */
  private void reportMissedEnabling(String userName) {
    if (StringUtils.isBlank(PropertyManager.getProperty(MATRIX_SERVER_URL))
        || StringUtils.equals(PropertyManager.getProperty(MATRIX_ADMIN_USERNAME), userName)) {
      return;
    }
    try {
      if (matrixService.hasOrMayGetChatAccount(userName)) {
        LOG.error("Could not enable the chat account of the user {}", userName);
      }
    } catch (Exception e) {
      LOG.error("Could not enable the chat account of the user {}", userName, e);
    }
  }

  private void joinRoomsOfSpaces(String userName, String matrixUserId) throws Exception { // NOSONAR
    ListAccess<Space> spaces = spaceService.getMemberSpaces(userName);
    Space[] spacesArray = spaces.load(0, spaces.getSize());
    for (Space space : spacesArray) {
      Room room = matrixService.getRoomBySpace(space);
      if (room != null && StringUtils.isNotBlank(room.getRoomId())) {
        matrixService.joinUserToRoom(room.getRoomId(), matrixUserId);
      }
    }
  }

  @Override
  public void postDelete(User user) throws Exception {
    closeChatAccount(user.getUserName());
  }

  /**
   * Closes the chat account of a user who is deleted or disabled, with the chat
   * turned off too. It never fails the operation on the user: a failure is
   * logged, and the closing isn't tried again.
   *
   * @param userName the user name
   */
  private void closeChatAccount(String userName) {
    try {
      if (!matrixService.closeUserAccount(userName)) {
        LOG.error("Could not close the chat account of the user {}", userName);
      }
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      LOG.error("Could not close the chat account of the user {}", userName, ie);
    } catch (Exception e) {
      LOG.error("Could not close the chat account of the user {}", userName, e);
    }
  }
}
