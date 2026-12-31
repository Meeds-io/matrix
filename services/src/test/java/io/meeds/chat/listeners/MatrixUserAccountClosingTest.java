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
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_USERNAME_PREFIX;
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

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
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
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.listeners.SocialUserEventListenerImpl;

import io.meeds.chat.MatrixBaseTest;
import io.meeds.chat.service.MatrixService;
import io.meeds.chat.service.model.ChatSettings;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * The chat account of a user who is deleted or disabled, with social's real
 * identities and listener.
 */
class MatrixUserAccountClosingTest extends MatrixBaseTest {

  @Autowired
  private OrganizationService organizationService;

  @Autowired
  private MatrixUserListener  matrixUserListener;

  @Autowired
  private SettingService      settingService;

  /** Another test of the same JVM configures its own prefix of the numeric names. */
  @BeforeEach
  void useTheDefaultPrefix() {
    PropertyManager.setProperty(MATRIX_USERNAME_PREFIX, "u");
  }

  @Test
  void disablingClosesTheRecordedAccount() throws Exception {
    stubClosing(true);
    createUser("982251", "u982251");
    createUser("Upper.Case98225", "upper.case98225");
    createUser("replaced name98225", "replaced-name98225");

    disable("982251");
    disable("Upper.Case98225");
    disable("replaced name98225");

    verifyClosed("@u982251:matrix.exo.tn");
    verifyClosed("@upper.case98225:matrix.exo.tn");
    verifyClosed("@replaced-name98225:matrix.exo.tn");
  }

  @Test
  void deletionClosesTheRecordedAccount() throws Exception {
    stubClosing(true);
    createUser("Deleted.98225", "deleted.98225");

    organizationService.getUserHandler().removeUser("Deleted.98225", true);

    verifyClosed("@deleted.98225:matrix.exo.tn");
  }

  @Test
  void deletionClosesTheAccountAfterSocialDeletedTheIdentity() throws Exception {
    stubClosing(true);
    User user = createUser("982252", "u982252");
    organizationService.getUserHandler().removeUser("982252", false);
    new SocialUserEventListenerImpl(getContainer()).postDelete(user);
    assertTrue(identityStorage.findIdentity(OrganizationIdentityProvider.NAME, "982252").isDeleted());

    matrixUserListener.postDelete(user);

    verifyClosed("@u982252:matrix.exo.tn");
    assertTrue(identityStorage.findIdentity(OrganizationIdentityProvider.NAME, "982252").isDeleted());
  }

  @Test
  void deletionClosesTheAccountBeforeSocialDeletesTheIdentity() throws Exception {
    stubClosing(true);
    User user = createUser("982253", "u982253");
    organizationService.getUserHandler().removeUser("982253", false);

    matrixUserListener.postDelete(user);
    new SocialUserEventListenerImpl(getContainer()).postDelete(user);

    verifyClosed("@u982253:matrix.exo.tn");
  }

  @Test
  void theAccountOfTheAdministratorIsNeverClosed() throws Exception {
    PropertyManager.setProperty(MATRIX_ADMIN_USERNAME, "Chat Admin98225");
    // the account recorded for this user is the chat administrator's
    createUser("chat-admin98225", "chat-admin98225");

    organizationService.getUserHandler().removeUser("chat-admin98225", true);

    verifyNoClosing();
  }

  @Test
  void theAdministratorWithANumericNameIsNeverClosed() throws Exception {
    // the derived id of a numeric name is prefixed, the configured name is not
    PropertyManager.setProperty(MATRIX_ADMIN_USERNAME, "982259");
    createUser("982259", "u982259");

    disable("982259");
    organizationService.getUserHandler().removeUser("982259", true);

    verifyNoClosing();
    assertNull(matrixService.findAccountToClose("982259"));
  }

  @Test
  void anAccountWhoseIdIsNotTheDerivedOneIsKept() throws Exception {
    createUser("other98225", "kept98225");
    ListAppender<ILoggingEvent> serviceLog = captureLog(MatrixService.class);
    ListAppender<ILoggingEvent> log = captureLog();

    organizationService.getUserHandler().removeUser("other98225", true);

    verifyNoClosing();
    assertEquals(1, warnings(serviceLog, "other98225"));
    assertEquals(List.of(), errors(log));
  }

  @Test
  void anAccountWhoseIdIsAnEnabledUsersIsKept() throws Exception {
    stubClosing(true);
    createUser("982254", "u982254");
    createUser("u982254", "u982254");
    createUser("982255", "u982255");
    createUser("u982255", "u982255");
    ListAppender<ILoggingEvent> serviceLog = captureLog(MatrixService.class);

    organizationService.getUserHandler().removeUser("982254", true);
    disable("u982255");

    verifyNoClosing();
    assertEquals(1, warnings(serviceLog, "982254"));
    assertEquals(1, warnings(serviceLog, "u982255"));

    // u982255 is disabled by now
    disable("982255");

    verifyClosed("@u982255:matrix.exo.tn");
  }

  @Test
  void savingAUserStoredAsDisabledSavesNoAccount() throws Exception {
    stubClosing(true);
    createUser("saved98225", "saved98225");
    User user = organizationService.getUserHandler().findUserByName("saved98225", UserStatus.ANY);
    clearInvocations(matrixHttpClient);
    organizationService.getUserHandler().saveUser(user, true);
    verifySaved(1);

    disable("saved98225");
    clearInvocations(matrixHttpClient);
    // the event's object doesn't say what is stored
    UserImpl event = new UserImpl("saved98225");
    event.setEnabled(false);
    matrixUserListener.postSave(event, false);
    event.setEnabled(true);
    matrixUserListener.postSave(event, false);

    verifySaved(0);
  }

  @Test
  void aUserWithoutAccountNeedsNothing() throws Exception {
    createUser("none98225", null);
    ListAppender<ILoggingEvent> log = captureLog();
    ListAppender<ILoggingEvent> serviceLog = captureLog(MatrixService.class);

    disable("none98225");
    organizationService.getUserHandler().removeUser("none98225", true);

    verifyNoClosing();
    assertEquals(List.of(), errors(log));
    assertEquals(0, warnings(serviceLog, "none98225"));
  }

  @Test
  void aRefusalIsReportedWithTheUserName() throws Exception {
    stubClosing(false);
    createUser("refused98225", "refused98225");
    ListAppender<ILoggingEvent> log = captureLog();

    assertDoesNotThrow(() -> organizationService.getUserHandler().removeUser("refused98225", true));

    assertNull(organizationService.getUserHandler().findUserByName("refused98225", UserStatus.ANY));
    assertEquals(1, errors(log).stream().filter(message -> message.contains("refused98225")).count());
  }

  @Test
  void aFailingChatServerNeverStopsTheDeletion() throws Exception {
    when(matrixHttpClient.disableAccount(anyString(), anyBoolean(),
                                         anyString())).thenThrow(new IllegalStateException("No answer"));
    createUser("silent98225", "silent98225");
    ListAppender<ILoggingEvent> log = captureLog();

    assertDoesNotThrow(() -> organizationService.getUserHandler().removeUser("silent98225", true));

    assertNull(organizationService.getUserHandler().findUserByName("silent98225", UserStatus.ANY));
    assertEquals(1, errors(log).stream().filter(message -> message.contains("silent98225")).count());
  }

  @Test
  void anUnavailableChatServerIsReportedWithTheUserName() throws Exception {
    createUser("down98225", "down98225");
    createUser("downdisabled98225", "downdisabled98225");
    ListAppender<ILoggingEvent> log = captureLog();
    ReflectionTestUtils.setField(matrixService, "serviceAvailable", false);
    try {
      organizationService.getUserHandler().removeUser("down98225", true);
      disable("downdisabled98225");
    } finally {
      ReflectionTestUtils.setField(matrixService, "serviceAvailable", true);
    }

    verifyNoClosing();
    assertEquals(1, errors(log).stream().filter(message -> message.contains("down98225")).count());
    assertEquals(1, errors(log).stream().filter(message -> message.contains("downdisabled98225")).count());
  }

  @Test
  void theAccountIsClosedWithTheChatTurnedOffToo() throws Exception {
    stubClosing(true);
    createUser("off98225", "off98225");
    createUser("offdisabled98225", "offdisabled98225");
    ListAppender<ILoggingEvent> log = captureLog();
    settingService.set(Context.GLOBAL,
                       Scope.APPLICATION,
                       CHAT_SETTINGS,
                       SettingValue.create(new ChatSettings(false, false, false).toString()));
    try {
      organizationService.getUserHandler().removeUser("off98225", true);
      disable("offdisabled98225");
    } finally {
      settingService.remove(Context.GLOBAL, Scope.APPLICATION, CHAT_SETTINGS);
    }

    verifyClosed("@off98225:matrix.exo.tn");
    verifyClosed("@offdisabled98225:matrix.exo.tn");
    assertEquals(List.of(), errors(log));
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

  private void disable(String userName) throws Exception {
    organizationService.getUserHandler().setEnabled(userName, false, true);
  }

  private void stubClosing(boolean closed) {
    when(matrixHttpClient.disableAccount(anyString(), anyBoolean(), anyString())).thenReturn(closed);
  }

  private void verifyClosed(String account) {
    verify(matrixHttpClient, times(1)).disableAccount(eq(account), eq(false), eq(accessToken));
  }

  private void verifyNoClosing() {
    verify(matrixHttpClient, never()).disableAccount(anyString(), anyBoolean(), anyString());
  }

  private void verifySaved(int times) {
    verify(matrixHttpClient, times(times)).saveUserAccount(any(),
                                                          anyString(),
                                                          anyBoolean(),
                                                          anyString(),
                                                          anyBoolean(),
                                                          anyBoolean());
  }

  private ListAppender<ILoggingEvent> captureLog() {
    return captureLog(MatrixUserListener.class);
  }

  private ListAppender<ILoggingEvent> captureLog(Class<?> loggingClass) {
    ListAppender<ILoggingEvent> appender = new ListAppender<>();
    appender.start();
    ((Logger) LoggerFactory.getLogger(loggingClass)).addAppender(appender);
    return appender;
  }

  private long warnings(ListAppender<ILoggingEvent> appender, String userName) {
    return appender.list.stream()
                        .filter(event -> event.getLevel() == Level.WARN)
                        .filter(event -> event.getFormattedMessage().contains(" " + userName + " "))
                        .count();
  }

  private List<String> errors(ListAppender<ILoggingEvent> appender) {
    return appender.list.stream()
                        .filter(event -> event.getLevel() == Level.ERROR)
                        .map(ILoggingEvent::getFormattedMessage)
                        .toList();
  }
}
