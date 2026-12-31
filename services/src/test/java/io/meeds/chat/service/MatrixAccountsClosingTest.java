/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2026 Meeds Association contact@meeds.io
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

import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_USERNAME_PREFIX;
import static io.meeds.chat.service.utils.MatrixConstants.USER_MATRIX_ID;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import org.exoplatform.commons.persistence.impl.EntityManagerService;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.SpaceIdentityProvider;
import org.exoplatform.social.core.listeners.SocialUserEventListenerImpl;

import io.meeds.chat.MatrixBaseTest;

import jakarta.persistence.EntityManager;

/**
 * The closing of the accounts of the deleted and disabled users over social's
 * real identity storage.
 */
class MatrixAccountsClosingTest extends MatrixBaseTest {

  @Autowired
  private OrganizationService          organizationService;

  @Autowired
  private MatrixSynchronizationService matrixSynchronizationService;

  /** Another test of the same JVM configures its own prefix of the numeric names. */
  @BeforeEach
  void useTheDefaultPrefix() {
    PropertyManager.setProperty(MATRIX_USERNAME_PREFIX, "u");
  }

  @Test
  void theAccountsOfTheDeletedAndDisabledUsersAreClosedPageByPage() throws Exception {
    when(matrixHttpClient.disableAccount(anyString(), anyBoolean(), anyString())).thenReturn(true);
    when(matrixHttpClient.disableAccount(eq("@catchrefused98225:matrix.exo.tn"), anyBoolean(), anyString())).thenReturn(false);

    delete(createUser("catchrefused98225", "catchrefused98225"));
    delete(createUser("4298225", "u4298225"));
    disable(createUser("Catch.Disabled98225", "catch.disabled98225"));
    createUser("catchenabled98225", "catchenabled98225");
    delete(createUser("catchnone98225", null));
    // an id that is an enabled user's
    createUser("catch-kept98225", "catch-kept98225");
    delete(createUser("catch kept98225", "catch-kept98225"));
    // ids that are not users' ones, longer than a page
    for (int i = 0; i < 6; i++) {
      Identity space = new Identity(SpaceIdentityProvider.NAME, "catchgap98225-" + i);
      identityStorage.saveIdentity(space);
    }
    delete(createUser("catchlast98225", "catchlast98225"));
    // enabled again after the listing
    createUser("catchback98225", "catchback98225");
    identityManager.processEnabledIdentity("catchback98225", false);
    restartRequest();

    closeAsTheUpgradeDoes();

    verifyClosed("@catchrefused98225:matrix.exo.tn");
    verifyClosed("@u4298225:matrix.exo.tn");
    verifyClosed("@catch.disabled98225:matrix.exo.tn");
    verifyClosed("@catchlast98225:matrix.exo.tn");
    verifyKept("@catchenabled98225:matrix.exo.tn");
    verifyKept("@catchback98225:matrix.exo.tn");
    verifyKept("@catch-kept98225:matrix.exo.tn");
  }

  /**
   * On a thread and a request of its own, as the upgrade runs its asynchronous
   * steps.
   */
  private void closeAsTheUpgradeDoes() throws Exception {
    PortalContainer container = getContainer();
    ExecutorService upgradeThread = Executors.newSingleThreadExecutor();
    try {
      upgradeThread.submit(() -> {
        ExoContainerContext.setCurrentContainer(container);
        RequestLifeCycle.begin(container);
        try {
          EntityManager entityManager = container.getComponentInstanceOfType(EntityManagerService.class).getEntityManager();

          assertThrows(IllegalStateException.class,
                       () -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers(2));

          // the caller's request doesn't hold what the pages read
          assertFalse(entityManager.isOpen());
        } finally {
          RequestLifeCycle.end();
        }
      }).get();
    } finally {
      upgradeThread.shutdown();
    }
  }

  private User createUser(String userName, String matrixId) throws Exception {
    User user = organizationService.getUserHandler().createUserInstance(userName);
    user.setFirstName("First");
    user.setLastName("Last");
    user.setEmail(userName.replace(' ', '.') + "@example.com");
    organizationService.getUserHandler().createUser(user, false);
    Profile profile = identityManager.getOrCreateUserIdentity(userName).getProfile();
    if (matrixId != null) {
      profile.getProperties().put(USER_MATRIX_ID, matrixId);
      identityManager.updateProfile(profile);
    }
    return user;
  }

  private void delete(User user) throws Exception {
    organizationService.getUserHandler().removeUser(user.getUserName(), false);
    new SocialUserEventListenerImpl(getContainer()).postDelete(user);
    restartRequest();
  }

  private void disable(User user) throws Exception {
    organizationService.getUserHandler().setEnabled(user.getUserName(), false, false);
    identityManager.processEnabledIdentity(user.getUserName(), false);
    restartRequest();
  }

  /** The next write starts on its own request, as between two operations. */
  private void restartRequest() {
    end();
    begin();
  }

  private void verifyClosed(String account) {
    verify(matrixHttpClient, times(1)).disableAccount(eq(account), eq(false), eq(accessToken));
  }

  private void verifyKept(String account) {
    verify(matrixHttpClient, never()).disableAccount(eq(account), anyBoolean(), anyString());
  }
}
