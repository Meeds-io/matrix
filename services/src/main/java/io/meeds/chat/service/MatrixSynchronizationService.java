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
package io.meeds.chat.service;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import io.meeds.chat.model.Room;
import org.apache.commons.lang3.StringUtils;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.commons.utils.ListAccess;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.jpa.search.ExtendProfileFilter;
import org.exoplatform.social.core.jpa.storage.RDBMSIdentityStorageImpl;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.SpaceFilter;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.springframework.stereotype.Service;

import static io.meeds.chat.service.utils.MatrixConstants.*;

@Service
public class MatrixSynchronizationService {

  private static final Log    LOG                = ExoLogger.getExoLogger(MatrixSynchronizationService.class);

  private MatrixService       matrixService;

  private SpaceService        spaceService;

  private OrganizationService organizationService;

  private IdentityManager     identityManager;

  private MatrixAgentPusherService agentPusherService;

  private static final int    SPACES_THRESHOLD   = 20;

  private static final int    LOADED_USERS_COUNT = 50;

  /** How many identity ids a page of the closing of the accounts covers. */
  private static final int    IDENTITY_IDS_PAGE  = 100;

  /** How many pages in a row may hold no user before the closing gives up. */
  private static final int    MAX_EMPTY_PAGES    = 1000;

  /**
   * Creates the synchronization service.
   *
   * @param matrixService the Matrix service
   * @param spaceService the space service
   * @param identityManager the identity manager
   * @param organizationService the organization service
   * @param agentPusherService the service keeping the digital workers' pushers
   */
  public MatrixSynchronizationService(MatrixService matrixService,
                                      SpaceService spaceService,
                                      IdentityManager identityManager,
                                      OrganizationService organizationService,
                                      MatrixAgentPusherService agentPusherService) {
    this.matrixService = matrixService;
    this.spaceService = spaceService;
    this.identityManager = identityManager;
    this.organizationService = organizationService;
    this.agentPusherService = agentPusherService;
  }

  /**
   * Closes the chat accounts of the users who are deleted or disabled. Every
   * user is tried, one call each, once all the users are read: an account whose
   * id is an enabled user's, or one whose state can't be read, is kept.
   *
   * @throws IllegalStateException when the chat server didn't confirm every
   *           closing, or the step didn't go through every user
   */
  public void closeAccountsOfDeletedAndDisabledUsers() {
    closeAccountsOfDeletedAndDisabledUsers(IDENTITY_IDS_PAGE);
  }

  void closeAccountsOfDeletedAndDisabledUsers(int pageSize) {
    LOG.info("Start:: close the chat accounts of the deleted and disabled users");
    // the ids of the enabled users, and of those whose state can't be read
    Set<String> keptUserIds = new HashSet<>();
    List<String> deletedOrDisabledUsers = new ArrayList<>();
    int failures = 0;
    // counted once, so that users who arrive meanwhile don't move the end
    int userIdentities = countUserIdentities();
    int readIdentities = 0;
    int emptyPages = 0;
    long firstId = 1;
    Identity[] identities;
    do {
      identities = loadUserIdentities(LongStream.range(firstId, firstId + pageSize).boxed().toList());
      for (Identity identity : identities) {
        String userName = identity.getRemoteId();
        try {
          if (!identity.isDeleted() && identity.isEnable() || isEnabledUser(userName)) {
            keptUserIds.add(matrixService.deriveMatrixUserName(userName));
          } else {
            deletedOrDisabledUsers.add(userName);
          }
        } catch (Exception e) {
          failures++;
          keptUserIds.add(matrixService.deriveMatrixUserName(userName));
          LOG.error("Could not close the chat account of the user {}", userName, e);
        }
      }
      // the caller's request holds what a page has read until it is restarted
      RequestLifeCycle.restartTransaction();
      readIdentities += identities.length;
      emptyPages = identities.length == 0 ? emptyPages + 1 : 0;
      if (emptyPages > MAX_EMPTY_PAGES) {
        long firstEmptyId = firstId - (long) MAX_EMPTY_PAGES * pageSize;
        throw new IllegalStateException(("Only %s of %s users are read, and none has an identity id from %s to %s:"
            + " the step runs again at the next start").formatted(readIdentities,
                                                                  userIdentities,
                                                                  firstEmptyId,
                                                                  firstId + pageSize - 1));
      }
      firstId += pageSize;
      // ids have gaps: an empty page ends the run once every identity is read
    } while (identities.length > 0 || readIdentities < userIdentities);
    if (!deletedOrDisabledUsers.isEmpty()) {
      waitForChatServer();
    }
    int closedAccounts = 0;
    for (String userName : deletedOrDisabledUsers) {
      String account = null;
      try {
        account = findAccountStillToClose(userName, keptUserIds);
      } catch (Exception e) {
        failures++;
        LOG.error("Could not close the chat account of the user {}", userName, e);
      }
      if (account != null) {
        if (!matrixService.isServiceAvailable()) {
          throw new IllegalStateException("The chat server is not available, the step runs again at the next start");
        }
        if (closeAccount(userName, account)) {
          closedAccounts++;
        } else {
          failures++;
        }
        if (Thread.currentThread().isInterrupted()) {
          throw new IllegalStateException("Interrupted while closing chat accounts, the step runs again at the next start");
        }
      }
      RequestLifeCycle.restartTransaction();
    }
    LOG.info("Summary :: {} chat accounts of deleted and disabled users closed, {} failures", closedAccounts, failures);
    if (failures > 0) {
      throw new IllegalStateException("%s failures while closing chat accounts, the step runs again at the next start".formatted(failures));
    }
  }

  /** The connection to the chat server starts with the platform, as the step does. */
  private void waitForChatServer() {
    try {
      matrixService.waitForConnectionAttempts();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting for the chat server, the step runs again at the next start", e);
    }
  }

  /**
   * Reads again, at the turn of a user listed as deleted or disabled, whether
   * the user is enabled: the account of a user re-enabled meanwhile is kept. So
   * is one whose id is kept since the listing, or when the same name, with or
   * without the prefix of the numeric names, is an enabled user's by now.
   */
  private String findAccountStillToClose(String userName, Set<String> keptUserIds) throws Exception { // NOSONAR
    if (isEnabledUser(userName)) {
      return null;
    }
    String account = matrixService.findAccountToClose(userName);
    if (account != null && (keptUserIds.contains(matrixService.deriveMatrixUserName(userName))
        || matrixService.isNameWithOrWithoutPrefixEnabled(userName))) {
      LOG.warn("The chat account of the user {} is kept: its id is an enabled user's, or one whose state can't be read", userName);
      return null;
    }
    return account;
  }

  private boolean isEnabledUser(String userName) throws Exception { // NOSONAR
    User user = organizationService.getUserHandler().findUserByName(userName, UserStatus.ANY);
    return user != null && user.isEnabled();
  }

  private boolean closeAccount(String userName, String account) {
    try {
      if (matrixService.disableAccount(account)) {
        return true;
      }
      LOG.error("Could not close the chat account of the user {}", userName);
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while closing the chat accounts", ie);
    } catch (Exception e) {
      LOG.error("Could not close the chat account of the user {}", userName, e);
    }
    return false;
  }

  /** The user identities of the given ids, the deleted and disabled ones included. */
  private Identity[] loadUserIdentities(List<Long> identityIds) {
    try {
      return listUserIdentities(identityIds).load(0, identityIds.size());
    } catch (Exception e) {
      throw new IllegalStateException("Could not read the user identities", e);
    }
  }

  private int countUserIdentities() {
    try {
      return listUserIdentities(null).getSize();
    } catch (Exception e) {
      throw new IllegalStateException("Could not count the user identities", e);
    }
  }

  private ListAccess<Identity> listUserIdentities(List<Long> identityIds) {
    ExtendProfileFilter filter = new ExtendProfileFilter();
    filter.setProviderId(OrganizationIdentityProvider.NAME);
    filter.setExcludeDeleted(false);
    filter.setExcludeDisabled(false);
    filter.setIdentityIds(identityIds);
    // only social's database storage lists the deleted identities, and the
    // Spring context doesn't have it: it is read from the portal container
    return CommonsUtils.getService(RDBMSIdentityStorageImpl.class).findByFilter(filter);
  }

  public void synchronizeSpaces() {
    long startupTime = System.currentTimeMillis();

    LOG.info("Start:: create Matrix rooms for spaces");
    int failedToMigrateSpaces = 0;
    int successfullyMigratedSpaces = 0;
    int spacesCount = 0;
    int ignoredSpaces = 0;

    RequestLifeCycle.begin(ExoContainerContext.getCurrentContainer());
    try {
      ListAccess<Space> spaces = spaceService.getAllSpacesByFilter(new SpaceFilter());
      spacesCount = spaces.getSize();
      int loadedSpaces = 0;
      while (loadedSpaces < spacesCount) {
        int actualSpacesToLoadCount =
                                    loadedSpaces + SPACES_THRESHOLD < spacesCount ? SPACES_THRESHOLD : spacesCount - loadedSpaces;
        Space[] spacesToMigrate = spaces.load(loadedSpaces, actualSpacesToLoadCount);
        for (Space space : spacesToMigrate) {
          Room room = matrixService.getRoomBySpace(space, true);
          if (room == null || StringUtils.isBlank(room.getRoomId()) && matrixService.isChatAuthorizedForSpace(space)) {
            try {
              String roomId = this.matrixService.createRoom(space);
              for (String member : space.getMembers()) {
                Identity memberIdentity = identityManager.getOrCreateUserIdentity(member);
                if (memberIdentity != null
                    && StringUtils.isNotBlank((String) memberIdentity.getProfile().getProperty(USER_MATRIX_ID))) {
                  String matrixIdOfUser = (String) memberIdentity.getProfile().getProperty(USER_MATRIX_ID);
                  matrixService.joinUserToRoom(roomId, matrixIdOfUser);
                }
              }
              matrixService.updateRoomAvatar(space, roomId);
              successfullyMigratedSpaces++;
            } catch (InterruptedException ie) {
              Thread.currentThread().interrupt();
              LOG.error("Could not create a room for space {}", space.getDisplayName(), ie);
              failedToMigrateSpaces++;
            } catch (Exception e) {
              LOG.error("Could not create a room for space {}", space.getDisplayName(), e);
              failedToMigrateSpaces++;
            }
          } else {
            matrixService.updateRoomAvatar(space, room.getRoomId());
            ignoredSpaces++;
            LOG.debug("The space {} has already a room with Id {}", space.getDisplayName(), room.getRoomId());
          }
        }
        loadedSpaces += spacesToMigrate.length;
      }
    } catch (InterruptedException ie) {
      Thread.currentThread().interrupt();
      throw new RuntimeException("Error while retrieving spaces", ie);
    } catch (Exception e) {
      throw new RuntimeException("Error while retrieving spaces", e);
    } finally {
      RequestLifeCycle.end();
    }
    LOG.info("Summary :: create Matrix rooms for spaces, {} created rooms for {} spaces, {} ignored spaces, {} rooms failed to be created !",
             successfullyMigratedSpaces,
             spacesCount,
             ignoredSpaces,
             failedToMigrateSpaces);
    if (failedToMigrateSpaces > 0) {
      throw new RuntimeException("Some spaces were not upgraded!");
    }
    LOG.info("End:: create Matrix rooms for spaces in {}", System.currentTimeMillis() - startupTime);
  }

  public void synchronizeUsers() {
    LOG.info("Start:: create Matrix accounts for users");
    long startupTime = System.currentTimeMillis();

    int totalCheckedUsers = 0;
    int totalUserCount = 0;

    ListAccess<User> users = null;
    String[] restrictedGroups = matrixService.getRestrictedGroups();
    if (restrictedGroups == null || restrictedGroups.length == 0) {
      restrictedGroups = new String[] { "/platform/users", "/platform/externals" };
    }
    // the accounts of a declared kind (digital workers) use chat wherever chat is restricted
    List<String> accountKindGroups = matrixService.getAccountKindGroups();
    restrictedGroups = Stream.concat(Arrays.stream(restrictedGroups), accountKindGroups.stream())
                             .distinct()
                             .toArray(String[]::new);

    for (String group : restrictedGroups) {
      RequestLifeCycle.begin(ExoContainerContext.getCurrentContainer());
      try {
        users = this.organizationService.getUserHandler().findUsersByGroupId(group);
        int checkedUsers = 0;
        int usersCount = users == null ? 0 : users.getSize();
        if (usersCount == 0) {
          LOG.warn("No users to migrate in group " + group
              + ", check that the group has already users, or that its name is wrong in the property matrix.restricted.users.groupId .");
        }

        while (checkedUsers < usersCount) {
          int usersToCheck = usersCount > checkedUsers + LOADED_USERS_COUNT ? LOADED_USERS_COUNT : (usersCount - checkedUsers);
          User[] usersArray = users.load(checkedUsers, usersToCheck);
          for (User user : usersArray) {
            Identity userIdentity = identityManager.getOrCreateUserIdentity(user.getUserName());
            Profile userProfile = userIdentity.getProfile();
            String userMatrixId = (String) userProfile.getProperty(USER_MATRIX_ID);
            String adminOfMatrix = PropertyManager.getProperty(MATRIX_ADMIN_USERNAME);
            if (StringUtils.isBlank(userMatrixId)) {
              try {
                boolean isNew = !userIdentity.getRemoteId().equals(adminOfMatrix);
                userMatrixId = matrixService.saveUserAccount(userIdentity, isNew);
              } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                LOG.warn("Can not create the user {} on Matrix", userIdentity.getRemoteId(), ie.getCause());
              } catch (Exception e) {
                LOG.warn("Can not create the user {} on Matrix", userIdentity.getRemoteId(), e.getCause());
              }
            }
            if (StringUtils.isNotBlank(userMatrixId)) {
              // Update user avatar
              matrixService.updateUserAvatar(userProfile, userMatrixId);

              // Add user to spaces already sync with Matrix
              ListAccess<Space> userSpaces = spaceService.getMemberSpaces(userIdentity.getRemoteId());
              Space[] spaceArray = userSpaces.load(0, userSpaces.getSize());
              for (Space space : spaceArray) {
                Room room = matrixService.getRoomBySpace(space);
                if (room != null && StringUtils.isNotBlank(room.getRoomId())) {
                  matrixService.joinUserToRoom(room.getRoomId(), userMatrixId);
                }
              }
              // a worker's pusher, so that it hears its mentions without waiting for the job
              if (accountKindGroups.contains(group)) {
                agentPusherService.enqueueIfDesired(userIdentity.getRemoteId());
              }
            }
          }
          checkedUsers += usersArray.length;
          LOG.info("Checked Matrix account for {} of {} users", checkedUsers, usersCount);
        }
        totalCheckedUsers += checkedUsers;
        totalUserCount += usersCount;
      } catch (InterruptedException ie) {
        Thread.currentThread().interrupt();
        throw new RuntimeException("Error while creating accounts for users on Matrix", ie);
      } catch (Exception e) {
        throw new RuntimeException("Error while creating accounts for users on Matrix", e);
      } finally {
        RequestLifeCycle.end();
      }
    }
    LOG.info("Summary :: create Matrix accounts for {} users, {} users were checked with their Matrix accounts, {} accounts failed to be created !",
             totalCheckedUsers,
             totalUserCount,
             totalUserCount - totalCheckedUsers);
    if (totalUserCount - totalCheckedUsers > 0) {
      throw new RuntimeException("Some user accounts were not synchronized with Matrix!");
    }
    LOG.info("End:: create Matrix accounts for users took {}", System.currentTimeMillis() - startupTime);
  }
}
