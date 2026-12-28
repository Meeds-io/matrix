/**
 * This file is part of the Meeds project (https://meeds.io/).
 *
 * Copyright (C) 2020 - 2026 Meeds Association contact@meeds.io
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
package io.meeds.chat.service.utils;

import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_SERVER_NAME;
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_SERVER_URL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

import java.net.http.HttpResponse;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.storage.api.IdentityStorage;

import io.meeds.chat.service.MatrixService;
import io.meeds.chat.storage.MatrixRoomStorage;
import io.meeds.social.space.template.service.SpaceTemplateService;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * What a save of a user sends to the chat server about the state of their
 * account.
 */
class MatrixAccountStateTest {

  private static final String      ACCOUNT_URL  = "http://matrix:8008/_synapse/admin/v2/users/@userone:matrix.exo.com";

  private static final String      ACCESS_TOKEN = "accessToken";

  private static final String      STATE_FIELD  = "deactivated";

  private MockedStatic<HTTPHelper> httpHelper;

  private MatrixService            matrixService;

  private Identity                 identity;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    PropertyManager.setProperty(MATRIX_SERVER_URL, "http://matrix:8008");
    PropertyManager.setProperty(MATRIX_SERVER_NAME, "matrix.exo.com");

    HttpResponse<String> response = mock(HttpResponse.class);
    when(response.statusCode()).thenReturn(200);
    when(response.body()).thenReturn("{\"name\": \"@userone:matrix.exo.com\", \"access_token\": \"userToken\"}");
    httpHelper = mockStatic(HTTPHelper.class);
    httpHelper.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString())).thenReturn(response);
    httpHelper.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString())).thenReturn(response);

    Profile profile = new Profile();
    profile.setProperty(Profile.FULL_NAME, "User One");
    profile.setProperty(Profile.EMAIL, "user@email.com");
    identity = new Identity();
    identity.setRemoteId("userone");
    identity.setProfile(profile);

    IdentityManager identityManager = mock(IdentityManager.class);
    when(identityManager.getOrCreateUserIdentity("userone")).thenReturn(identity);
    matrixService = new MatrixService(mock(MatrixRoomStorage.class),
                                      identityManager,
                                      mock(IdentityStorage.class),
                                      mock(OrganizationService.class),
                                      new MatrixHttpClient(),
                                      mock(CacheService.class),
                                      mock(SettingService.class),
                                      mock(SpaceTemplateService.class));
    ReflectionTestUtils.setField(matrixService, "matrixAccessToken", ACCESS_TOKEN);
  }

  @AfterEach
  void tearDown() {
    httpHelper.close();
  }

  @Test
  void anOrdinarySaveSendsNoAccountState() throws Exception {
    matrixService.saveUserAccount(identity, false);

    JsonNode account = sentAccount();
    assertFalse(account.has(STATE_FIELD));
    assertFalse(account.has("password"));
    assertEquals("User One", account.get("displayname").asString());
    assertTrue(account.has("threepids"));
  }

  @Test
  void theCreationSendsNoAccountState() throws Exception {
    matrixService.saveUserAccount(identity, true);

    JsonNode account = sentAccount();
    assertFalse(account.has(STATE_FIELD));
    assertTrue(account.has("password"));
  }

  @Test
  void anEnablingSendsTheAccountState() throws Exception {
    matrixService.saveUserAccount(identity, false, true, true);

    JsonNode account = sentAccount();
    assertTrue(account.has(STATE_FIELD));
    assertFalse(account.get(STATE_FIELD).booleanValue());
  }

  @Test
  void aDisablingSendsTheAccountState() throws Exception {
    matrixService.saveUserAccount(identity, false, true, false);

    JsonNode account = sentAccount();
    assertTrue(account.has(STATE_FIELD));
    assertTrue(account.get(STATE_FIELD).booleanValue());
  }

  private JsonNode sentAccount() {
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    httpHelper.verify(() -> HTTPHelper.sendHttpPutRequest(eq(ACCOUNT_URL), eq(ACCESS_TOKEN), payload.capture()));
    return new ObjectMapper().readTree(payload.getValue());
  }

}
