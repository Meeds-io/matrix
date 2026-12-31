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
package io.meeds.chat.listeners;

import static io.meeds.chat.service.utils.MatrixConstants.CHAT_SETTINGS;
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_ADMIN_USERNAME;
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_RESTRICTED_USERS_GROUP;
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_SERVER_URL;
import static io.meeds.chat.service.utils.MatrixConstants.USER_MATRIX_ID;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.UserStatus;
import org.exoplatform.services.organization.impl.UserImpl;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.space.model.Space;

import io.meeds.chat.MatrixBaseTest;
import io.meeds.chat.service.model.ChatSettings;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * The chat account of a user who is enabled.
 */
class MatrixUserEnablingTest extends MatrixBaseTest {

  @Autowired
  private OrganizationService organizationService;

  @Autowired
  private SettingService      settingService;

  @Test
  void aUserCreatedDisabledGetsAnAccountWhenEnabled() throws Exception {
    Space space = getSpaceInstance(1);
    // the members of the space get their accounts at its creation
    clearInvocations(matrixHttpClient);
    createDisabledUser("enable98225a");
    verifySaved(0);
    addDisabledMember(space, "enable98225a");
    clearInvocations(matrixHttpClient, agentPusherService);

    enable("enable98225a");

    // the administrator's request waits for the chat server no longer than this
    verify(matrixHttpClient, times(1)).createUserAccount(any(Identity.class),
                                                         eq("enable98225a"),
                                                         eq(accessToken),
                                                         eq(Duration.ofSeconds(10)));
    verifySaved(0);
    verify(matrixHttpClient, never()).disableAccount(anyString(), anyBoolean(), anyString());
    assertEquals("@enable98225a:matrix.meeds.tn", matrixService.getMatrixIdForUser("enable98225a"));
    verify(matrixHttpClient, times(1)).joinUserToRoom(matrixRoomId, "@enable98225a:matrix.meeds.tn", accessToken);
    verify(agentPusherService, times(1)).enqueueIfDesired("enable98225a");
  }

  @Test
  void anEnabledUserWithAnAccountIsEnabledInIt() throws Exception {
    Space space = getSpaceInstance(1);
    createUser("enable98225b");
    spaceService.addMember(space, "enable98225b");
    setMatrixId("enable98225b", "@kept98225:matrix.exo.tn");
    organizationService.getUserHandler().setEnabled("enable98225b", false, false);
    clearInvocations(matrixHttpClient, agentPusherService);

    enable("enable98225b");

    verifySaved(1);
    verify(matrixHttpClient, times(1)).saveUserAccount(any(),
                                                       eq("enable98225b"),
                                                       eq(false),
                                                       eq(accessToken),
                                                       eq(true),
                                                       eq(true));
    verify(matrixHttpClient, times(1)).joinUserToRoom(matrixRoomId, "@kept98225:matrix.exo.tn", accessToken);
    verify(agentPusherService, times(1)).enqueueIfDesired("enable98225b");
  }

  @Test
  void withTheChatTurnedOffAnAccountIsEnabledAndNoneIsCreated() throws Exception {
    createUser("enable98225f");
    setMatrixId("enable98225f", "@off98225:matrix.exo.tn");
    organizationService.getUserHandler().setEnabled("enable98225f", false, false);
    createDisabledUser("enable98225g");
    clearInvocations(matrixHttpClient, agentPusherService);
    settingService.set(Context.GLOBAL,
                       Scope.APPLICATION,
                       CHAT_SETTINGS,
                       SettingValue.create(new ChatSettings(false, false, false).toString()));
    try {
      enable("enable98225f");
      enable("enable98225g");
    } finally {
      settingService.remove(Context.GLOBAL, Scope.APPLICATION, CHAT_SETTINGS);
    }

    verifySaved(1);
    verify(matrixHttpClient, times(1)).saveUserAccount(any(),
                                                       eq("enable98225f"),
                                                       eq(false),
                                                       eq(accessToken),
                                                       eq(true),
                                                       eq(true));
    verify(matrixHttpClient, never()).createUserAccount(any(Identity.class), anyString(), anyString(), any());
    assertNull(matrixService.getMatrixIdForUser("enable98225g"));
  }

  @Test
  void aUserTheChatDoesNotServeGetsNoAccount() throws Exception {
    Space space = getSpaceInstance(1);
    PropertyManager.setProperty(MATRIX_RESTRICTED_USERS_GROUP, "/platform/chat98225");
    try {
      createDisabledUser("enable98225c");
      createDisabledUser("enable98225d");
      addDisabledMember(space, "enable98225c");
      clearInvocations(matrixHttpClient, agentPusherService);

      enable("enable98225c");
      PropertyManager.setProperty(MATRIX_RESTRICTED_USERS_GROUP, "");
      PropertyManager.setProperty(MATRIX_ADMIN_USERNAME, "enable98225d");
      enable("enable98225d");
    } finally {
      PropertyManager.setProperty(MATRIX_RESTRICTED_USERS_GROUP, "");
    }

    verifySaved(0);
    verify(matrixHttpClient, never()).createUserAccount(any(Identity.class), anyString(), anyString(), any());
    verify(matrixHttpClient, never()).joinUserToRoom(anyString(), anyString(), anyString());
    verify(agentPusherService, never()).enqueueIfDesired(anyString());
    assertNull(matrixService.getMatrixIdForUser("enable98225c"));
    assertNull(matrixService.getMatrixIdForUser("enable98225d"));
  }

  @Test
  void enablingDoesNotFailWhenTheChatServerFails() throws Exception {
    createDisabledUser("enable98225e");
    when(matrixHttpClient.createUserAccount(any(Identity.class),
                                            anyString(),
                                            anyString(),
                                            any())).thenThrow(new IllegalStateException("The chat server does not answer"));
    ListAppender<ILoggingEvent> log = captureLog();
    clearInvocations(matrixHttpClient, agentPusherService);

    assertDoesNotThrow(() -> enable("enable98225e"));

    assertTrue(organizationService.getUserHandler().findUserByName("enable98225e", UserStatus.ANY).isEnabled());
    assertEquals(1, countErrors(log, "enable98225e"));
    // the first call that fails ends the calls to the chat server
    verify(matrixHttpClient, never()).joinUserToRoom(anyString(), anyString(), anyString());
    verify(agentPusherService, times(1)).enqueueIfDesired("enable98225e");
  }

  @Test
  void anUnavailableChatServerIsReportedWithTheUserName() throws Exception {
    createDisabledUser("enable98225h");
    ListAppender<ILoggingEvent> log = captureLog();
    clearInvocations(matrixHttpClient, agentPusherService);
    ReflectionTestUtils.setField(matrixService, "serviceAvailable", false);
    try {
      assertDoesNotThrow(() -> enable("enable98225h"));
    } finally {
      ReflectionTestUtils.setField(matrixService, "serviceAvailable", true);
    }

    assertTrue(organizationService.getUserHandler().findUserByName("enable98225h", UserStatus.ANY).isEnabled());
    assertEquals(1, countErrors(log, "enable98225h"));
    verifySaved(0);
    verify(matrixHttpClient, never()).createUserAccount(any(Identity.class), anyString(), anyString(), any());
  }

  /**
   * With the chat server unavailable, only the enabling of a user who has a chat
   * account, or would get one, is logged.
   */
  @Test
  void anUnavailableChatServerIsReportedForTheUsersOfTheChatOnly() throws Exception {
    createUser("enable98225i");
    setMatrixId("enable98225i", "@off98225i:matrix.exo.tn");
    organizationService.getUserHandler().setEnabled("enable98225i", false, false);
    for (String userName : List.of("enable98225j", "enable98225k", "enable98225l", "enable98225m")) {
      createDisabledUser(userName);
    }
    String serverUrl = PropertyManager.getProperty(MATRIX_SERVER_URL);
    String administrator = PropertyManager.getProperty(MATRIX_ADMIN_USERNAME);
    ListAppender<ILoggingEvent> log = captureLog();
    ReflectionTestUtils.setField(matrixService, "serviceAvailable", false);
    try {
      settingService.set(Context.GLOBAL,
                         Scope.APPLICATION,
                         CHAT_SETTINGS,
                         SettingValue.create(new ChatSettings(false, false, false).toString()));
      enable("enable98225i");
      enable("enable98225j");
      settingService.remove(Context.GLOBAL, Scope.APPLICATION, CHAT_SETTINGS);

      PropertyManager.setProperty(MATRIX_RESTRICTED_USERS_GROUP, "/platform/chat98225");
      enable("enable98225k");
      PropertyManager.setProperty(MATRIX_RESTRICTED_USERS_GROUP, "");

      PropertyManager.setProperty(MATRIX_ADMIN_USERNAME, "enable98225l");
      enable("enable98225l");
      PropertyManager.setProperty(MATRIX_ADMIN_USERNAME, administrator);

      PropertyManager.setProperty(MATRIX_SERVER_URL, "");
      enable("enable98225m");
    } finally {
      settingService.remove(Context.GLOBAL, Scope.APPLICATION, CHAT_SETTINGS);
      PropertyManager.setProperty(MATRIX_RESTRICTED_USERS_GROUP, "");
      PropertyManager.setProperty(MATRIX_ADMIN_USERNAME, administrator);
      PropertyManager.setProperty(MATRIX_SERVER_URL, serverUrl);
      ReflectionTestUtils.setField(matrixService, "serviceAvailable", true);
    }

    assertEquals(1, countErrors(log, "enable98225i"), "a recorded account, the chat turned off");
    assertEquals(0, countErrors(log, "enable98225j"), "no account, the chat turned off");
    assertEquals(0, countErrors(log, "enable98225k"), "a user the chat does not serve");
    assertEquals(0, countErrors(log, "enable98225l"), "the chat administrator");
    assertEquals(0, countErrors(log, "enable98225m"), "no chat server configured");
  }

  private ListAppender<ILoggingEvent> captureLog() {
    ListAppender<ILoggingEvent> log = new ListAppender<>();
    log.start();
    ((Logger) LoggerFactory.getLogger(MatrixUserListener.class)).addAppender(log);
    return log;
  }

  private long countErrors(ListAppender<ILoggingEvent> log, String userName) {
    return log.list.stream()
                   .filter(event -> event.getLevel() == Level.ERROR)
                   .filter(event -> event.getFormattedMessage().contains(userName))
                   .count();
  }

  private User newUser(String userName) {
    User user = organizationService.getUserHandler().createUserInstance(userName);
    user.setFirstName("First");
    user.setLastName("Last");
    user.setEmail(userName + "@example.com");
    return user;
  }

  private void createUser(String userName) throws Exception {
    organizationService.getUserHandler().createUser(newUser(userName), false);
  }

  private void createDisabledUser(String userName) throws Exception {
    User user = newUser(userName);
    ((UserImpl) user).setEnabled(false);
    organizationService.getUserHandler().createUser(user, true);
  }

  /**
   * Only an enabled user can be added to a space: the user is made a member,
   * then disabled again, with no chat account.
   */
  private void addDisabledMember(Space space, String userName) throws Exception {
    organizationService.getUserHandler().setEnabled(userName, true, false);
    spaceService.addMember(space, userName);
    setMatrixId(userName, "");
    organizationService.getUserHandler().setEnabled(userName, false, false);
  }

  private void enable(String userName) throws Exception {
    organizationService.getUserHandler().setEnabled(userName, true, true);
  }

  private void setMatrixId(String userName, String matrixId) {
    Profile profile = identityManager.getOrCreateUserIdentity(userName).getProfile();
    profile.setProperty(USER_MATRIX_ID, matrixId);
    identityManager.updateProfile(profile);
  }

  private void verifySaved(int times) throws Exception {
    verify(matrixHttpClient, times(times)).saveUserAccount(any(),
                                                          anyString(),
                                                          anyBoolean(),
                                                          anyString(),
                                                          anyBoolean(),
                                                          anyBoolean());
  }
}
