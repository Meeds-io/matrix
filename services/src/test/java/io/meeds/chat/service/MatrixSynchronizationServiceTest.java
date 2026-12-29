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

import io.meeds.chat.model.Room;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.commons.utils.ListAccess;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserHandler;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.organization.impl.UserImpl;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.jpa.storage.RDBMSIdentityStorageImpl;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.profile.ProfileFilter;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.ws.frameworks.json.impl.JsonException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static io.meeds.chat.service.utils.MatrixConstants.USER_MATRIX_ID;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class MatrixSynchronizationServiceTest {

  MatrixSynchronizationService matrixSynchronizationService;

  MatrixService                matrixService;

  private SpaceService         spaceService;

  private IdentityManager      identityManager;

  private OrganizationService  organizationService;

  private MatrixAgentPusherService agentPusherService;

  @BeforeEach
  void setUp() throws Exception {
    spaceService = mock(SpaceService.class);
    identityManager = mock(IdentityManager.class);
    matrixService = mock(MatrixService.class);
    organizationService = mock(OrganizationService.class);
    agentPusherService = mock(MatrixAgentPusherService.class);
    UserHandler userHandler = mock(UserHandler.class);
    when(matrixService.deriveMatrixUserName(anyString())).thenAnswer(invocation -> invocation.getArgument(0));
    matrixSynchronizationService = mock(MatrixSynchronizationService.class);
    ListAccess<Identity> userIdentitiesListAccess = mock(ListAccess.class);
    when(userIdentitiesListAccess.getSize()).thenReturn(3);
    ListAccess<Identity> nextUserIdentities = mock(ListAccess.class);
    when(nextUserIdentities.getSize()).thenReturn(3);
    Identity user1Identity = new Identity("user1");
    user1Identity.setRemoteId("user1");
    Identity user2Identity = new Identity("user2");
    user2Identity.setRemoteId("user2");
    Identity user3Identity = new Identity("user3");
    user3Identity.setRemoteId("user3");
    Identity user4Identity = new Identity("user4");
    user4Identity.setRemoteId("user4");
    Identity user5Identity = new Identity("user5");
    user5Identity.setRemoteId("user5");
    Profile user1Profile = new Profile(user1Identity);
    Profile user2Profile = new Profile(user2Identity);
    Profile user3Profile = new Profile(user3Identity);
    Profile user4Profile = new Profile(user4Identity);
    Profile user5Profile = new Profile(user5Identity);
    user1Profile.setProperty(USER_MATRIX_ID, "user1");
    user2Profile.setProperty(USER_MATRIX_ID, "user2");
    user3Profile.setProperty(USER_MATRIX_ID, "user3");
    user4Profile.setProperty(USER_MATRIX_ID, "user4");
    user5Profile.setProperty(USER_MATRIX_ID, "user5");
    user1Identity.setProfile(user1Profile);
    user2Identity.setProfile(user2Profile);
    user3Identity.setProfile(user3Profile);
    user4Identity.setProfile(user4Profile);
    user5Identity.setProfile(user5Profile);
    when(userIdentitiesListAccess.load(anyInt(), anyInt())).thenReturn(new Identity[] { user1Identity, user2Identity, user3Identity });
    when(nextUserIdentities.load(anyInt(), anyInt())).thenReturn(new Identity[] { user1Identity, user4Identity, user5Identity });
    when(identityManager.getIdentitiesByProfileFilter(eq(OrganizationIdentityProvider.NAME),
                                                      any(ProfileFilter.class),
                                                      anyBoolean())).thenReturn(userIdentitiesListAccess).thenReturn(nextUserIdentities);

    when(identityManager.getOrCreateUserIdentity("user1")).thenReturn(user1Identity);
    when(identityManager.getOrCreateUserIdentity("user2")).thenReturn(user2Identity);
    when(identityManager.getOrCreateUserIdentity("user3")).thenReturn(user3Identity);
    when(identityManager.getOrCreateUserIdentity("user4")).thenReturn(user4Identity);
    when(identityManager.getOrCreateUserIdentity("user5")).thenReturn(user5Identity);

    User user1 = new UserImpl("user1");
    User user2 = new UserImpl("user2");
    User user3 = new UserImpl("user3");
    User user4 = new UserImpl("user4");
    User user5 = new UserImpl("user5");
    ListAccess<User> usersListAccess = mock(ListAccess.class);
    when(usersListAccess.load(anyInt(), anyInt())).thenReturn(new User[] { user1, user2, user3 });
    when(usersListAccess.getSize()).thenReturn(3);
    
    ListAccess<User> externalsListAccess = mock(ListAccess.class);
    when(externalsListAccess.load(anyInt(), anyInt())).thenReturn(new User[] { user1, user4, user5 });
    when(externalsListAccess.getSize()).thenReturn(3);
    when(organizationService.getUserHandler()).thenReturn(userHandler);
    when(organizationService.getUserHandler().findUsersByGroupId("/platform/users")).thenReturn(usersListAccess);
    when(organizationService.getUserHandler().findUsersByGroupId("/platform/externals")).thenReturn(externalsListAccess);

    Space space = new Space();
    space.setId(1);
    space.setMembers(new String[] { "user1", "user2", "user3" });
    ListAccess<Space> spaces = mock(ListAccess.class);
    when(spaces.getSize()).thenReturn(1);
    when(spaces.load(anyInt(), anyInt())).thenReturn(new Space[] { space });
    when(spaceService.getMemberSpaces(anyString())).thenReturn(spaces);

    // spaces data
    when(spaceService.getAllSpacesByFilter(any())).thenReturn(spaces);

    matrixSynchronizationService = new MatrixSynchronizationService(matrixService,
                                                                    spaceService,
                                                                    identityManager,
                                                                    organizationService,
                                                                    agentPusherService);

  }

  @Test
  void synchronizeSpaces() throws Exception {
    when(matrixService.createRoom(any())).thenReturn("!indexOfCreatedRoom:matrix.server.tn");
    matrixSynchronizationService.synchronizeSpaces();
    verify(matrixService, times(1)).createRoom(any());
    verify(matrixService, times(3)).joinUserToRoom(anyString(), anyString());
    verify(matrixService, times(1)).updateRoomAvatar(any(), anyString());

    Room room = new Room();
    room.setRoomId("!ThisIsAnIdentifierOfARoom:matrix.exo.tn");
    room.setSpaceId(1L);
    when(matrixService.getRoomBySpace(any(), anyBoolean())).thenReturn(room);

    matrixSynchronizationService.synchronizeSpaces();
    verify(matrixService, times(1)).createRoom(any());
    verify(matrixService, times(2)).updateRoomAvatar(any(), anyString());
  }

  @Test
  void synchronizeUsers() throws JsonException, IOException, InterruptedException {
    matrixSynchronizationService.synchronizeUsers();
    verify(matrixService, times(6)).updateUserAvatar(any(), anyString());
  }

  /** The accounts of a declared kind get a chat account, whatever the restriction. */
  @Test
  void synchronizeUsersIncludesTheDeclaredKindsGroups() throws Exception {
    when(matrixService.getRestrictedGroups()).thenReturn(new String[] { "/platform/externals" });
    when(matrixService.getAccountKindGroups()).thenReturn(List.of("/platform/agents", "/platform/externals"));
    Identity leaIdentity = new Identity("lea");
    leaIdentity.setRemoteId("lea");
    leaIdentity.setProfile(new Profile(leaIdentity));
    when(identityManager.getOrCreateUserIdentity("lea")).thenReturn(leaIdentity);
    ListAccess<User> agents = mock(ListAccess.class);
    when(agents.getSize()).thenReturn(1);
    when(agents.load(anyInt(), anyInt())).thenReturn(new User[] { new UserImpl("lea") });
    when(organizationService.getUserHandler().findUsersByGroupId("/platform/agents")).thenReturn(agents);

    matrixSynchronizationService.synchronizeUsers();

    verify(organizationService.getUserHandler(), times(1)).findUsersByGroupId("/platform/externals");
    verify(organizationService.getUserHandler(), times(1)).findUsersByGroupId("/platform/agents");
    verify(organizationService.getUserHandler(), never()).findUsersByGroupId("/platform/users");
    verify(matrixService).saveUserAccount(leaIdentity, true);
  }

  /**
   * A worker the synchronization gives an account gets its pusher turn at
   * once, and the members of the other groups queue none.
   */
  @Test
  void synchronizeUsersQueuesThePusherTurnOfTheDeclaredKindsMembers() throws Exception {
    when(matrixService.getRestrictedGroups()).thenReturn(new String[] { "/platform/externals" });
    when(matrixService.getAccountKindGroups()).thenReturn(List.of("/platform/agents"));
    Identity leaIdentity = new Identity("lea");
    leaIdentity.setRemoteId("lea");
    leaIdentity.setProfile(new Profile(leaIdentity));
    when(identityManager.getOrCreateUserIdentity("lea")).thenReturn(leaIdentity);
    when(matrixService.saveUserAccount(leaIdentity, true)).thenReturn("@lea:matrix.exo.tn");
    ListAccess<User> agents = mock(ListAccess.class);
    when(agents.getSize()).thenReturn(1);
    when(agents.load(anyInt(), anyInt())).thenReturn(new User[] { new UserImpl("lea") });
    when(organizationService.getUserHandler().findUsersByGroupId("/platform/agents")).thenReturn(agents);
    Identity bobIdentity = new Identity("bob");
    bobIdentity.setRemoteId("bob");
    bobIdentity.setProfile(new Profile(bobIdentity));
    when(identityManager.getOrCreateUserIdentity("bob")).thenReturn(bobIdentity);
    when(matrixService.saveUserAccount(bobIdentity, true)).thenReturn("@bob:matrix.exo.tn");
    ListAccess<User> externals = mock(ListAccess.class);
    when(externals.getSize()).thenReturn(1);
    when(externals.load(anyInt(), anyInt())).thenReturn(new User[] { new UserImpl("bob") });
    when(organizationService.getUserHandler().findUsersByGroupId("/platform/externals")).thenReturn(externals);

    matrixSynchronizationService.synchronizeUsers();

    verify(agentPusherService).enqueueIfDesired("lea");
    verify(agentPusherService, never()).enqueueIfDesired("bob");
  }

  @Test
  void closingWithoutAnyAccountNeedsNoChatServer() throws Exception {
    when(matrixService.findAccountToClose("disabled")).thenReturn(null);

    try (MockedStatic<CommonsUtils> ignored = listOneDisabledUser()) {
      assertDoesNotThrow(() -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService).findAccountToClose("disabled");
    verify(matrixService, never()).disableAccount(anyString());
  }

  @Test
  void closingAnAccountFailsWhileTheChatServerIsNotAvailable() throws Exception {
    when(matrixService.findAccountToClose("disabled")).thenReturn("@disabled:matrix.server.tn");
    when(matrixService.isServiceAvailable()).thenReturn(false);

    try (MockedStatic<CommonsUtils> ignored = listOneDisabledUser()) {
      assertThrows(IllegalStateException.class, () -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService, never()).disableAccount(anyString());
  }

  @Test
  void closingWaitsForAChatServerConnectedAfterTheStepStarted() throws Exception {
    when(matrixService.findAccountToClose("disabled")).thenReturn("@disabled:matrix.server.tn");
    when(matrixService.disableAccount("@disabled:matrix.server.tn")).thenReturn(true);
    when(matrixService.isServiceAvailable()).thenReturn(false);
    doAnswer(invocation -> {
      when(matrixService.isServiceAvailable()).thenReturn(true);
      return null;
    }).when(matrixService).waitForConnectionAttempts();

    try (MockedStatic<CommonsUtils> ignored = listOneDisabledUser()) {
      assertDoesNotThrow(() -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService).disableAccount("@disabled:matrix.server.tn");
  }

  @Test
  void anInterruptionEndsTheWaitForTheChatServer() throws Exception {
    when(matrixService.findAccountToClose("disabled")).thenReturn("@disabled:matrix.server.tn");
    when(matrixService.isServiceAvailable()).thenReturn(true);
    doThrow(new InterruptedException()).when(matrixService).waitForConnectionAttempts();

    try (MockedStatic<CommonsUtils> ignored = listOneDisabledUser()) {
      assertThrows(IllegalStateException.class, () -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
      assertTrue(Thread.currentThread().isInterrupted());
    } finally {
      Thread.interrupted();
    }

    verify(matrixService, never()).disableAccount(anyString());
  }

  @Test
  void aUserWhoseStateCannotBeReadIsAFailureAndTheNextOneIsClosed() throws Exception {
    when(organizationService.getUserHandler().findUserByName("unread",
                                                             UserStatus.ANY)).thenThrow(new IllegalStateException("No answer"));

    assertOnlyTheNextAccountIsClosed();

    verify(matrixService, never()).findAccountToClose("unread");
  }

  @Test
  void aUserWhoseAccountCannotBeReadIsAFailureAndTheNextOneIsClosed() throws Exception {
    when(matrixService.findAccountToClose("unread")).thenThrow(new IllegalStateException("No answer"));

    assertOnlyTheNextAccountIsClosed();
  }

  /** The step fails, so that it runs again, once every user is tried. */
  private void assertOnlyTheNextAccountIsClosed() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(),
                                                userIdentity("unread", false),
                                                userIdentity("next", false));
    when(identities.getSize()).thenReturn(2);
    when(matrixService.isServiceAvailable()).thenReturn(true);
    when(matrixService.findAccountToClose("next")).thenReturn("@next:matrix.server.tn");
    when(matrixService.disableAccount(anyString())).thenReturn(true);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertThrows(IllegalStateException.class, () -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService, times(1)).disableAccount(anyString());
    verify(matrixService).disableAccount("@next:matrix.server.tn");
  }

  @Test
  void closingEndsWhenTheCountGrowsAfterTheLastPage() throws Exception {
    AtomicInteger pages = new AtomicInteger();
    ListAccess<Identity> identities = listPages(pages, userIdentity("enabled", true));
    // a user arrives once the pages are being read
    when(identities.getSize()).thenAnswer(invocation -> pages.get() == 0 ? 1 : 2);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertDoesNotThrow(() -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    // no user to close, nothing to wait for
    verify(matrixService, never()).waitForConnectionAttempts();
  }

  @Test
  void closingGivesUpWhenAUserIsNeverRead() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(), userIdentity("enabled", true));
    when(identities.getSize()).thenReturn(2);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      IllegalStateException failure =
                                    assertThrows(IllegalStateException.class,
                                                 () -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());

      assertTrue(failure.getMessage().contains("1 of 2 users"), failure.getMessage());
      assertTrue(failure.getMessage().contains("from 101 to 100200:"), failure.getMessage());
    }
  }

  @Test
  void anInterruptionEndsTheClosing() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(),
                                                userIdentity("first", false),
                                                userIdentity("second", false));
    when(identities.getSize()).thenReturn(2);
    when(matrixService.findAccountToClose("first")).thenReturn("@first:matrix.server.tn");
    when(matrixService.findAccountToClose("second")).thenReturn("@second:matrix.server.tn");
    when(matrixService.isServiceAvailable()).thenReturn(true);
    when(matrixService.disableAccount("@first:matrix.server.tn")).thenAnswer(invocation -> {
      Thread.currentThread().interrupt();
      return false;
    });

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertThrows(IllegalStateException.class, () -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
      assertTrue(Thread.currentThread().isInterrupted());
    } finally {
      Thread.interrupted();
    }

    verify(matrixService, never()).disableAccount("@second:matrix.server.tn");
  }

  @Test
  void closingGoesOverGapsBetweenUsers() throws Exception {
    ListAccess<Identity> identities = mock(ListAccess.class);
    AtomicInteger pages = new AtomicInteger();
    // two gaps, each shorter than the empty pages allowed in a row, not their sum
    when(identities.load(anyInt(), anyInt())).thenAnswer(invocation -> {
      int page = pages.incrementAndGet();
      return page == 1 || page == 601 || page == 1201 ? new Identity[] { userIdentity("enabled", true) } : new Identity[0];
    });
    when(identities.getSize()).thenReturn(3);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertDoesNotThrow(() -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }
  }

  @Test
  void theCallersRequestIsRestartedAfterEachPageAndClosing() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(),
                                                userIdentity("enabled", true),
                                                userIdentity("disabled", false));
    when(identities.getSize()).thenReturn(2);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities);
        MockedStatic<RequestLifeCycle> requestLifeCycle = mockStatic(RequestLifeCycle.class)) {
      matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers();

      // two pages and one user to close
      requestLifeCycle.verify(RequestLifeCycle::restartTransaction, times(3));
    }
  }

  @Test
  void anAccountIsKeptForAUserListedAsDisabledAndStoredAsEnabled() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(),
                                                userIdentity("listed", false),
                                                userIdentity("gone", false));
    when(identities.getSize()).thenReturn(2);
    UserImpl listed = new UserImpl("listed");
    listed.setEnabled(true);
    when(organizationService.getUserHandler().findUserByName("listed", UserStatus.ANY)).thenReturn(listed);
    when(matrixService.deriveMatrixUserName(anyString())).thenReturn("listed");
    when(matrixService.findAccountToClose("gone")).thenReturn("@listed:matrix.server.tn");
    when(matrixService.isServiceAvailable()).thenReturn(true);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertDoesNotThrow(() -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService).findAccountToClose("gone");
    verify(matrixService, never()).disableAccount(anyString());
  }

  @Test
  void aUserEnabledWhileTheUsersAreReadKeepsItsAccount() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(), userIdentity("back", false));
    when(identities.getSize()).thenReturn(1);
    UserImpl disabled = new UserImpl("back");
    disabled.setEnabled(false);
    UserImpl enabled = new UserImpl("back");
    enabled.setEnabled(true);
    when(organizationService.getUserHandler().findUserByName("back", UserStatus.ANY)).thenReturn(disabled, enabled);
    when(matrixService.findAccountToClose("back")).thenReturn("@back:matrix.server.tn");
    when(matrixService.isServiceAvailable()).thenReturn(true);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertDoesNotThrow(() -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService, never()).disableAccount(anyString());
  }

  @Test
  void anAccountIsKeptWhenTheNameWithThePrefixIsEnabledAfterTheListing() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(), userIdentity("123", false));
    when(identities.getSize()).thenReturn(1);
    when(matrixService.findAccountToClose("123")).thenReturn("@u123:matrix.server.tn");
    when(matrixService.isServiceAvailable()).thenReturn(true);
    // enabled during the wait that follows the listing
    doAnswer(invocation -> {
      when(matrixService.isNameWithOrWithoutPrefixEnabled("123")).thenReturn(true);
      return null;
    }).when(matrixService).waitForConnectionAttempts();

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertDoesNotThrow(() -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService).findAccountToClose("123");
    verify(matrixService, never()).disableAccount(anyString());
  }

  @Test
  void anAccountIsKeptWhenTheStateOfTheNameWithThePrefixCannotBeRead() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(), userIdentity("123", false), userIdentity("u123", false));
    when(identities.getSize()).thenReturn(2);
    when(organizationService.getUserHandler().findUserByName("u123",
                                                             UserStatus.ANY)).thenThrow(new IllegalStateException("No answer"));
    when(matrixService.deriveMatrixUserName("123")).thenReturn("u123");
    when(matrixService.findAccountToClose("123")).thenReturn("@u123:matrix.server.tn");
    when(matrixService.isServiceAvailable()).thenReturn(true);

    try (MockedStatic<CommonsUtils> ignored = storageListing(identities)) {
      assertThrows(IllegalStateException.class, () -> matrixSynchronizationService.closeAccountsOfDeletedAndDisabledUsers());
    }

    verify(matrixService).findAccountToClose("123");
    verify(matrixService, never()).disableAccount(anyString());
  }

  private MockedStatic<CommonsUtils> listOneDisabledUser() throws Exception {
    ListAccess<Identity> identities = listPages(new AtomicInteger(), userIdentity("disabled", false));
    when(identities.getSize()).thenReturn(1);
    return storageListing(identities);
  }

  private Identity userIdentity(String userName, boolean enabled) {
    Identity identity = new Identity(userName);
    identity.setRemoteId(userName);
    identity.setEnable(enabled);
    return identity;
  }

  /** A first page holding these identities, then empty ones. */
  private ListAccess<Identity> listPages(AtomicInteger pages, Identity... firstPage) throws Exception {
    ListAccess<Identity> identities = mock(ListAccess.class);
    when(identities.load(anyInt(), anyInt())).thenAnswer(invocation -> {
      int page = pages.incrementAndGet();
      if (page > 5000) {
        throw new AssertionError("The closing doesn't end");
      }
      return page == 1 ? firstPage : new Identity[0];
    });
    return identities;
  }

  private MockedStatic<CommonsUtils> storageListing(ListAccess<Identity> identities) {
    RDBMSIdentityStorageImpl identityStorage = mock(RDBMSIdentityStorageImpl.class);
    when(identityStorage.findByFilter(any())).thenReturn(identities);
    MockedStatic<CommonsUtils> commonsUtils = mockStatic(CommonsUtils.class);
    commonsUtils.when(() -> CommonsUtils.getService(RDBMSIdentityStorageImpl.class)).thenReturn(identityStorage);
    return commonsUtils;
  }
}
