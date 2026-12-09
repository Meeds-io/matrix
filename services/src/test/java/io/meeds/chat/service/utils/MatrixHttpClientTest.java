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
package io.meeds.chat.service.utils;

import io.meeds.chat.model.Events;
import io.meeds.chat.model.MatrixMessage;
import io.meeds.chat.model.MatrixRoomPermissions;
import io.meeds.chat.model.MatrixUserPermission;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.services.organization.User;
import org.exoplatform.services.organization.impl.UserImpl;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.ws.frameworks.json.impl.JsonException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.json.JSONObject;

import java.io.IOException;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import static io.meeds.chat.service.utils.MatrixConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class MatrixHttpClientTest {

  // A room id returned by createRoom on matrixdotorg/synapse:v1.165.0 (default room version 12)
  private static final String ROOM_V12_ID = "!-GWecwzq27coEHKwQSgJnr2PzFDU_Pm6opoUwNkL_s8";

  MockedStatic<HTTPHelper> MATRIX_HTTP_HELPER;

  String                   jwtToken         = "ThisIsAJWTToken";

  String                   accessToken      = "ThisIsAnAccessTokenForUser";

  HttpResponse<String>     responseOK;

  HttpResponse<String>     responseTooManyRequests;

  MatrixHttpClient         matrixHttpClient = new MatrixHttpClient();

  private HttpResponse     responseNotOK;

  @Test
  void getAccessToken() throws JsonException, IOException, InterruptedException {
    // response OK
    when(responseOK.statusCode()).thenReturn(200);
    when(responseOK.body()).thenReturn("{\"access_token\":\"thisIsAnAccessToken\"}");

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString())).thenReturn(responseOK);
    String result = "";
    try {
      result = matrixHttpClient.getAccessToken(jwtToken);
    } catch (Exception e) {
      fail();
      throw e;
    }
    assertNotNull(result);
    assertEquals("thisIsAnAccessToken", result);

    // response 429
    HttpResponse response1 = mock(HttpResponse.class);
    when(response1.statusCode()).thenReturn(429);
    when(response1.body()).thenReturn("{\"retry_after_ms\":\"120\"}");

    HttpResponse response2 = mock(HttpResponse.class);
    when(response2.statusCode()).thenReturn(200);
    when(response2.body()).thenReturn("{\"access_token\":\"thisIsAnAccessToken\"}");

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString()))
                      .thenReturn(response1, response2);
    try {
      result = matrixHttpClient.getAccessToken(jwtToken);
    } catch (Exception e) {
      fail();
      throw e;
    }
    assertNotNull(result);
    assertEquals("thisIsAnAccessToken", result);
    verify(response1, times(1)).body();
    verify(response2, times(1)).body();
  }

  @BeforeEach
  void setUp() {
    PropertyManager.setProperty(MATRIX_SERVER_URL, "http://matrix:8008");
    PropertyManager.setProperty(MATRIX_SERVER_NAME, "matrix.exo.com");
    PropertyManager.setProperty(SHARED_SECRET_REGISTRATION, "sharedSecretRegistration");
    MATRIX_HTTP_HELPER = mockStatic(HTTPHelper.class);
    responseOK = mock(HttpResponse.class);
    when(responseOK.statusCode()).thenReturn(200);

    responseTooManyRequests = mock(HttpResponse.class);
    when(responseTooManyRequests.statusCode()).thenReturn(429);
    when(responseTooManyRequests.body()).thenReturn("{\"retry_after_ms\":\"120\"}");

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(anyString(), anyString())).thenReturn(responseOK);
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString())).thenReturn(responseOK);
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString(), any()))
                      .thenReturn(responseOK);
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString())).thenReturn(responseOK);

    responseNotOK = mock(HttpResponse.class);
    when(responseNotOK.statusCode()).thenReturn(500);

  }

  @AfterEach
  void tearDown() {
    MATRIX_HTTP_HELPER.close();
  }

  @Test
  void updateUserDisplayName() {
    // response OK
    try {
      matrixHttpClient.updateUserDisplayName("@user:matrix.server.com", "Chat Bot", accessToken);
    } catch (Exception e) {
      fail();
    }

    // response 429
    HttpResponse response1 = mock(HttpResponse.class);
    when(response1.statusCode()).thenReturn(429);
    when(response1.body()).thenReturn("{\"retry_after_ms\":\"120\"}");

    HttpResponse response2 = mock(HttpResponse.class);
    when(response2.statusCode()).thenReturn(200);

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString()))
                      .thenReturn(response1, response2);
    try {
      matrixHttpClient.updateUserDisplayName("@user:matrix.server.com", "Chat Bot", accessToken);
    } catch (Exception e) {
      fail();
    }
    verify(response1, times(1)).body();
    verify(response2, times(0)).body();

  }

  @Test
  void getUserDisplayName() throws JsonException, IOException, InterruptedException {
    // response OK
    when(responseOK.body()).thenReturn("{\"displayname\":\"Chat Bot\"}");

    String displayName = matrixHttpClient.getUserDisplayName("@user:matrix.server.com", accessToken);
    assertNotNull(displayName);
    assertEquals("Chat Bot", displayName);
  }

  @Test
  void authenticateUser() {
    when(responseOK.body()).thenReturn("{\"access_token\":\"Access token for ali\"}");

    String result = null;
    try {
      result = matrixHttpClient.authenticateUser("ali", "password");
      assertNotNull(result);
      assertEquals("Access token for ali", result);
      verify(responseOK, times(1)).body();
    } catch (Exception e) {
      fail();
    }
    // Error HTTP 429 : too many requests

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseTooManyRequests, responseOK);
    try {
      result = matrixHttpClient.authenticateUser("ali", "password");

      assertNotNull(result);
      assertEquals("Access token for ali", result);
      verify(responseTooManyRequests, times(1)).body();
      verify(responseOK, times(2)).body();

    } catch (Exception e) {
      fail();
    }

  }

  @Test
  void createRoom() {
    when(responseOK.body()).thenReturn("{\"room_id\":\"!RoomIdentifier:matrix.exo.com\"}");

    String result = null;
    try {
      result = matrixHttpClient.createRoom("Internal Communication",
                                           "Discussion room for planning internal news and announcements communication",
                                           accessToken);
      assertNotNull(result);
      assertEquals("!RoomIdentifier", result);
      verify(responseOK, times(1)).body();
    } catch (Exception e) {
      fail();
    }
    // Error HTTP 429 : too many requests

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseTooManyRequests, responseOK);
    try {
      result = matrixHttpClient.createRoom("Internal Communication",
                                           "Discussion room for planning internal news and announcements communication",
                                           accessToken);

      assertNotNull(result);
      assertEquals("!RoomIdentifier", result);
      verify(responseTooManyRequests, times(1)).body();
      verify(responseOK, times(2)).body();

    } catch (Exception e) {
      fail();
    }

  }

  @Test
  void createUserAccount() {
    when(responseOK.body()).thenReturn("{\"user_id\":\"@harun:matrix.exo.com\"}");

    HttpResponse nonceResponse = mock(HttpResponse.class);
    when(nonceResponse.statusCode()).thenReturn(200);
    when(nonceResponse.body()).thenReturn("{\"nonce\":\"ThisIsANonce\"}");
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(anyString(), anyString())).thenReturn(nonceResponse);

    User user = new UserImpl("harun");
    String result = null;

    result = matrixHttpClient.createUserAccount(user, accessToken);
    assertNotNull(result);
    assertEquals("@harun:matrix.exo.com", result);
    verify(responseOK, times(1)).body();

  }

  @Test
  void testUpdateUserDisplayName() {
  }

  @Test
  void saveUserAccount() {
    Identity identity = new Identity();
    identity.setRemoteId("userOne");
    Profile profile = new Profile();
    profile.setProperty(Profile.FULL_NAME, "User One");
    profile.setProperty(Profile.EMAIL, "user@email.com");
    identity.setProfile(profile);
    String userId = "userOneOnMatrix";

    when(responseOK.body()).thenReturn("{\"name\": \"@userOneOnMatrix:matrix.meeds.tn\",\"access_token\":\"accessTokenForUserOne\"}");
    String returnedUserId = matrixHttpClient.saveUserAccount(identity, userId, true, accessToken);
    assertNotNull(returnedUserId);
    assertEquals(userId, returnedUserId);

    returnedUserId = matrixHttpClient.saveUserAccount(identity, userId, false, accessToken, true, true);
    assertNotNull(returnedUserId);
    assertEquals(userId, returnedUserId);

    returnedUserId = matrixHttpClient.saveUserAccount(identity, userId, false, accessToken, true, false);
    assertNotNull(returnedUserId);
    assertEquals(userId, returnedUserId);

    // username with only digits
    // Default prefix : u
    userId = "12";
    when(responseOK.body()).thenReturn("{\"name\": \"@u12:matrix.meeds.tn\",\"access_token\":\"accessTokenForU12\"}");
    returnedUserId = matrixHttpClient.saveUserAccount(identity, userId, false, accessToken, true, false);
    assertNotNull(returnedUserId);
    assertEquals("u" + userId, returnedUserId);

    // Customized prefix : user
    userId = "12";
    when(responseOK.body()).thenReturn("{\"name\": \"@user12:matrix.meeds.tn\",\"access_token\":\"accessTokenForUser12\"}");
    PropertyManager.setProperty(MATRIX_USERNAME_PREFIX, "user");
    returnedUserId = matrixHttpClient.saveUserAccount(identity, userId, false, accessToken, true, false);
    assertNotNull(returnedUserId);
    assertEquals("user" + userId, returnedUserId);
    // Customized prefix : user
    userId = "12";
    when(responseOK.body()).thenReturn("{\"name\": \"@user12:matrix.meeds.tn\",\"access_token\":\"accessTokenForUser12\"}");
    PropertyManager.setProperty(MATRIX_USERNAME_PREFIX, "user");
    returnedUserId = matrixHttpClient.saveUserAccount(identity, userId, false, accessToken, true, false);
    assertNotNull(returnedUserId);
    assertEquals("user" + userId, returnedUserId);

    // Customized prefix : user
    userId = "12";
    when(responseOK.body()).thenReturn("{\"name\": \"@user12:matrix.meeds.tn\",\"access_token\":\"accessTokenForUser12\"}");
    PropertyManager.setProperty(MATRIX_USERNAME_PREFIX, "user");
    returnedUserId = matrixHttpClient.saveUserAccount(identity, userId, false, accessToken, true, false);
    assertNotNull(returnedUserId);
    assertEquals("user" + userId, returnedUserId);

  }

  @Test
  void disableAccount() {
  }

  @Test
  void renameRoom() {
  }

  @Test
  void inviteUserToRoom() {
  }

  @Test
  void kickUserFromRoom() {
  }

  @Test
  void joinUserToRoom() {
    String matrixUserId = "userIdOnMatrix";
    String roomId = "matrixRoomId";
    boolean result = matrixHttpClient.joinUserToRoom(roomId, matrixUserId, accessToken);
    assertTrue(result);

    // Error HTTP 429 : too many requests

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseTooManyRequests, responseOK);
    try {
      result = matrixHttpClient.joinUserToRoom(roomId, matrixUserId, accessToken);

      assertTrue(result);
      verify(responseTooManyRequests, times(1)).body();

    } catch (Exception e) {
      fail();
    }
    // Error HTTP 500

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseNotOK);
    try {
      result = matrixHttpClient.joinUserToRoom(roomId, matrixUserId, accessToken);

      assertFalse(result);
      verify(responseNotOK, times(1)).body();

    } catch (Exception e) {
      fail();
    }
  }

  @Test
  void isUserMemberOfRoom() throws IOException, InterruptedException {
    String matrixUserId = "user";
    String roomId = "matrixRoomId";

    when(responseOK.body()).thenReturn("""
        {
          "joined": {
            "@user:matrix.exo.com": {
              "display_name": "User",
              "avatar_url": null
            }
          }
        }""");
    boolean result = matrixHttpClient.isUserMemberOfRoom(roomId, matrixUserId, accessToken);
    assertTrue(result);

    result = matrixHttpClient.isUserMemberOfRoom(roomId, "otherUser", accessToken);
    assertFalse(result);

    // Error HTTP 500
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(anyString(), anyString())).thenReturn(responseNotOK);
    result = matrixHttpClient.isUserMemberOfRoom(roomId, matrixUserId, accessToken);
    assertFalse(result);
  }

  @Test
  void makeUserAdminInRoom() {
  }

  /**
   * A room version 12 room id (MSC4291) has no server part: createRoom returns
   * it unchanged.
   */
  @Test
  void createRoomKeepsRoomVersion12IdUnchanged() throws Exception {
    when(responseOK.body()).thenReturn("{\"room_id\":\"" + ROOM_V12_ID + "\"}");

    String result = matrixHttpClient.createRoom("Internal Communication", "Discussion room", accessToken);

    assertEquals(ROOM_V12_ID, result);
  }

  /**
   * A space room stored without its server part gets it back, a room version 12
   * id and a direct message's full id are sent unchanged.
   */
  @Test
  void updateRoomSettingsTargetsTheFullRoomIdOfEachStoredShape() throws Exception {
    MatrixRoomPermissions matrixRoomPermissions = new MatrixRoomPermissions();
    matrixRoomPermissions.setUsers(List.of());
    matrixRoomPermissions.setEvents(new Events("roomName", "50", "50", "50", "50", "50", "50", "50"));
    when(responseOK.body()).thenReturn("{\"event_id\": \"thisIsAnEventId\"}");

    matrixHttpClient.updateRoomSettings("!legacyRoom", matrixRoomPermissions, accessToken);
    matrixHttpClient.updateRoomSettings(ROOM_V12_ID, matrixRoomPermissions, accessToken);
    matrixHttpClient.updateRoomSettings("!dmRoom:matrix.exo.com", matrixRoomPermissions, accessToken);

    String roomsPath = "http://matrix:8008/_matrix/client/v3/rooms/";
    String statePath = "/state/m.room.power_levels/";
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpPutRequest(eq(roomsPath + "!legacyRoom:matrix.exo.com" + statePath),
                                                                  anyString(),
                                                                  anyString()));
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpPutRequest(eq(roomsPath + ROOM_V12_ID + statePath),
                                                                  anyString(),
                                                                  anyString()));
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpPutRequest(eq(roomsPath + "!dmRoom:matrix.exo.com" + statePath),
                                                                  anyString(),
                                                                  anyString()));
  }

  // m.room.create events read with ?format=event from matrixdotorg/synapse:v1.165.0
  private static final String CREATE_EVENT_V12 =
      "{\"content\":{\"room_version\":\"12\"},\"event_id\":\"$gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio\","
      + "\"origin_server_ts\":1795080405377,\"room_id\":\"!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio\","
      + "\"sender\":\"@probe:matrix.exo.com\",\"state_key\":\"\",\"type\":\"m.room.create\",\"unsigned\":{\"age\":1224}}";

  private static final String CREATE_EVENT_V12_ADDITIONAL_CREATOR =
      "{\"content\":{\"additional_creators\":[\"@bob:matrix.exo.com\"],\"room_version\":\"12\"},"
      + "\"event_id\":\"$cu4-_9nU4BM1sJhPGcLS8vTIgE5xC4Nmnc8f2mPlwfQ\",\"origin_server_ts\":1795080405838,"
      + "\"room_id\":\"!cu4-_9nU4BM1sJhPGcLS8vTIgE5xC4Nmnc8f2mPlwfQ\",\"sender\":\"@probe:matrix.exo.com\","
      + "\"state_key\":\"\",\"type\":\"m.room.create\",\"unsigned\":{\"age\":852}}";

  private static final String CREATE_EVENT_V11 =
      "{\"content\":{\"room_version\":\"11\"},\"event_id\":\"$yf9MYMZPouxLJ1A_LwGifSP9aPExy3xb2Kcir7M62lY\","
      + "\"origin_server_ts\":1795080406230,\"room_id\":\"!LDnGjVkoeSLuWGwsiP:matrix.exo.com\","
      + "\"sender\":\"@probe:matrix.exo.com\",\"state_key\":\"\",\"type\":\"m.room.create\",\"unsigned\":{\"age\":549}}";

  private JSONObject sendPowerLevelsWithCreateEvent(String roomId, int createStatus, String createEvent, String... users)
                                                                                                            throws Exception {
    HttpResponse<String> createResponse = mock(HttpResponse.class);
    when(createResponse.statusCode()).thenReturn(createStatus);
    when(createResponse.body()).thenReturn(createEvent);
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(contains("/state/m.room.create/?format=event"), anyString(), any(Duration.class)))
                      .thenReturn(createResponse);
    when(responseOK.body()).thenReturn("{\"event_id\": \"thisIsAnEventId\"}");

    MatrixRoomPermissions matrixRoomPermissions = new MatrixRoomPermissions();
    matrixRoomPermissions.setUsers(java.util.Arrays.stream(users).map(user -> new MatrixUserPermission(user, "50")).toList());
    matrixRoomPermissions.setEvents(new Events("roomName", "50", "50", "50", "50", "50", "50", "50"));
    matrixRoomPermissions.setUserDefault("0");
    matrixRoomPermissions.setEventsDefault("0");
    matrixRoomPermissions.setStateDefault("50");
    matrixRoomPermissions.setBan("50");
    matrixRoomPermissions.setKick("50");
    matrixRoomPermissions.setRedact("50");
    matrixRoomPermissions.setInvite("100");
    matrixRoomPermissions.setHistorical("100");
    matrixHttpClient.updateRoomSettings(roomId, matrixRoomPermissions, accessToken);

    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpPutRequest(contains("/state/m.room.power_levels/"),
                                                                  anyString(),
                                                                  payload.capture()));
    return new JSONObject(payload.getValue()).getJSONObject("users");
  }

  /**
   * Synapse refuses a room version 12 power levels event listing a creator in
   * its users ("Creator user ... must not appear in content.users").
   */
  @Test
  void updateRoomSettingsLeavesTheCreatorOutOfARoomVersion12Room() throws Exception {
    JSONObject users = sendPowerLevelsWithCreateEvent("!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio",
                                                      200,
                                                      CREATE_EVENT_V12,
                                                      "@probe:matrix.exo.com",
                                                      "@carol:matrix.exo.com");
    assertEquals(Set.of("@carol:matrix.exo.com"), users.keySet());
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpGetRequest(eq("http://matrix:8008/_matrix/client/v3/rooms/"
        + "!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio/state/m.room.create/?format=event"), anyString(), eq(Duration.ofSeconds(10))));
  }

  @Test
  void updateRoomSettingsLeavesTheAdditionalCreatorsOutOfARoomVersion12Room() throws Exception {
    JSONObject users = sendPowerLevelsWithCreateEvent("!cu4-_9nU4BM1sJhPGcLS8vTIgE5xC4Nmnc8f2mPlwfQ",
                                                      200,
                                                      CREATE_EVENT_V12_ADDITIONAL_CREATOR,
                                                      "@bob:matrix.exo.com",
                                                      "@carol:matrix.exo.com");
    assertEquals(Set.of("@carol:matrix.exo.com"), users.keySet());
  }

  @Test
  void updateRoomSettingsLeavesTheCreatorOutOfAnUnstableRoomVersionWithCreatorPower() throws Exception {
    JSONObject users = sendPowerLevelsWithCreateEvent("!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio",
                                                      200,
                                                      CREATE_EVENT_V12.replace("\"room_version\":\"12\"",
                                                                               "\"room_version\":\"org.matrix.hydra.11\""),
                                                      "@probe:matrix.exo.com",
                                                      "@carol:matrix.exo.com");
    assertEquals(Set.of("@carol:matrix.exo.com"), users.keySet());
  }

  @Test
  void updateRoomSettingsSendsTheUsersUnchangedWhenTheCreateEventIsNotJson() throws Exception {
    JSONObject users = sendPowerLevelsWithCreateEvent("!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio",
                                                      200,
                                                      "<html>Bad gateway</html>",
                                                      "@probe:matrix.exo.com",
                                                      "@carol:matrix.exo.com");
    assertEquals(Set.of("@probe:matrix.exo.com", "@carol:matrix.exo.com"), users.keySet());
  }

  /**
   * Up to room version 11 the creator's power comes from the users map: leaving
   * it out would demote the admin user to users_default.
   */
  @Test
  void updateRoomSettingsKeepsTheCreatorInARoomVersion11Room() throws Exception {
    JSONObject users = sendPowerLevelsWithCreateEvent("!LDnGjVkoeSLuWGwsiP",
                                                      200,
                                                      CREATE_EVENT_V11,
                                                      "@probe:matrix.exo.com",
                                                      "@carol:matrix.exo.com");
    assertEquals(Set.of("@probe:matrix.exo.com", "@carol:matrix.exo.com"), users.keySet());
  }

  @Test
  void updateRoomSettingsSendsTheUsersUnchangedWhenTheCreateEventCannotBeRead() throws Exception {
    JSONObject users = sendPowerLevelsWithCreateEvent("!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio",
                                                      403,
                                                      "{\"errcode\":\"M_FORBIDDEN\"}",
                                                      "@probe:matrix.exo.com",
                                                      "@carol:matrix.exo.com");
    assertEquals(Set.of("@probe:matrix.exo.com", "@carol:matrix.exo.com"), users.keySet());
  }

  @Test
  void updateRoomSettingsDoesNotReadTheCreateEventWhenNoUserIsSent() throws Exception {
    JSONObject users = sendPowerLevelsWithCreateEvent("!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio", 200, CREATE_EVENT_V12);
    assertTrue(users.isEmpty());
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpGetRequest(contains("m.room.create"), anyString(), any(Duration.class)),
                              never());
  }

  @Test
  void updateRoomSettingsSendsTheUsersUnchangedWhenTheCreateEventReadTimesOut() throws Exception {
    assertUsersSentUnchangedWhenTheCreateEventReadThrows(new HttpTimeoutException("request timed out"));
  }

  @Test
  void updateRoomSettingsSendsTheUsersUnchangedWhenTheCreateEventReadFails() throws Exception {
    assertUsersSentUnchangedWhenTheCreateEventReadThrows(new java.net.ConnectException("Connection refused"));
  }

  private void assertUsersSentUnchangedWhenTheCreateEventReadThrows(IOException failure) throws Exception {
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(contains("m.room.create"), anyString(), any(Duration.class)))
                      .thenThrow(failure);
    when(responseOK.body()).thenReturn("{\"event_id\": \"thisIsAnEventId\"}");
    MatrixRoomPermissions matrixRoomPermissions = new MatrixRoomPermissions();
    matrixRoomPermissions.setUsers(List.of(new MatrixUserPermission("@probe:matrix.exo.com", "100")));
    matrixRoomPermissions.setEvents(new Events("roomName", "50", "50", "50", "50", "50", "50", "50"));

    assertEquals("thisIsAnEventId",
                 matrixHttpClient.updateRoomSettings("!gJ84KwPFIuxJtsJ2QBAJ9Vno_JtK--kVs7bH5C0xEio",
                                                     matrixRoomPermissions,
                                                     accessToken));
    ArgumentCaptor<String> payload = ArgumentCaptor.forClass(String.class);
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), payload.capture()));
    assertEquals(Set.of("@probe:matrix.exo.com"), new JSONObject(payload.getValue()).getJSONObject("users").keySet());
  }

  @Test
  void getRoomSettings() {
  }

  @Test
  void updateRoomSettings() throws JsonException, IOException, InterruptedException {
    String roomId = "matrixRoomId";
    MatrixRoomPermissions matrixRoomPermissions = new MatrixRoomPermissions();
    MatrixUserPermission userPermission = new MatrixUserPermission();
    userPermission.setUserName("userOne");
    userPermission.setUserRole(SIMPLE_USER_ROLE);
    matrixRoomPermissions.setUsers(List.of(userPermission));
    Events events = new Events("roomName", "50", "50", "50", "50", "50", "50", "50");
    matrixRoomPermissions.setEvents(events);

    HttpResponse<String> createResponse = mock(HttpResponse.class);
    when(createResponse.statusCode()).thenReturn(200);
    when(createResponse.body()).thenReturn(CREATE_EVENT_V11);
    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(contains("m.room.create"), anyString(), any(Duration.class)))
                      .thenReturn(createResponse);
    when(responseOK.body()).thenReturn("{\"event_id\": \"thisIsAnEventId\"}");
    String result = matrixHttpClient.updateRoomSettings(roomId, matrixRoomPermissions, accessToken);
    assertNotNull(result);
    assertEquals("thisIsAnEventId", result);

    // Error HTTP 429 : too many requests

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseTooManyRequests, responseOK);
    try {
      result = matrixHttpClient.updateRoomSettings(roomId, matrixRoomPermissions, accessToken);

      assertNotNull(result);
      verify(responseTooManyRequests, times(1)).body();
      verify(responseOK, times(2)).body();

    } catch (Exception e) {
      fail();
    }

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString())).thenReturn(responseNotOK);
    try {
      matrixHttpClient.updateRoomSettings(roomId, matrixRoomPermissions, accessToken);
      fail();
    } catch (Exception e) {
      // Expected
    }
  }

  @Test
  void uploadFile() {
  }

  @Test
  void updateRoomAvatar() {
    String roomId = "matrixRoomId";
    String avatarUrl = "/path/to/avatar/url";
    boolean result = matrixHttpClient.updateRoomAvatar(roomId, avatarUrl, accessToken);
    assertTrue(result);

    // Error HTTP 429 : too many requests

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseTooManyRequests, responseOK);
    try {
      result = matrixHttpClient.updateRoomAvatar(roomId, avatarUrl, accessToken);

      assertTrue(result);
      verify(responseTooManyRequests, times(1)).body();

    } catch (Exception e) {
      fail();
    }

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString())).thenReturn(responseNotOK);
    try {
      matrixHttpClient.updateRoomAvatar(roomId, avatarUrl, accessToken);
      fail();
    } catch (Exception e) {
      // Expected
    }

  }

  @Test
  void updateUserAvatar() {
    String userId = "matrixIdOfUserOne";
    String avatarUrl = "/path/to/avatar/url";
    boolean result = matrixHttpClient.updateUserAvatar(userId, avatarUrl, accessToken);
    assertTrue(result);

    // Error HTTP 429 : too many requests

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseTooManyRequests, responseOK);
    try {
      result = matrixHttpClient.updateUserAvatar(userId, avatarUrl, accessToken);
      assertTrue(result);
      verify(responseTooManyRequests, times(1)).body();

    } catch (Exception e) {
      fail();
    }

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString())).thenReturn(responseNotOK);
    result = matrixHttpClient.updateUserAvatar(userId, avatarUrl, accessToken);
    assertFalse(result);
  }

  @Test
  void deleteRoom() {
  }

  @Test
  void getUserPresence() {
    when(responseOK.body()).thenReturn("{\"last_active_ago\": 420845,\"presence\": \"online\"}");

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(anyString(), anyString())).thenReturn(responseOK);
    String result = null;
    try {
      result = matrixHttpClient.getUserPresence("user", accessToken);
    } catch (Exception e) {
      fail();
    }
    assertNotNull(result);
    assertEquals("online", result);
    verify(responseOK, times(1)).body();
  }

  @Test
  void setUserPresence() {
    when(responseOK.body()).thenReturn("{}");

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString())).thenReturn(responseOK);
    String result = null;
    try {
      result = matrixHttpClient.setUserPresence("user", "online", "I am online", accessToken);
    } catch (Exception e) {
      fail();
    }
    assertNotNull(result);
    verify(responseOK, times(1)).body();

    // Error HTTP 429 : too many requests

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPutRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseTooManyRequests, responseOK);
    try {
      result = matrixHttpClient.setUserPresence("user", "online", "I am online", accessToken);

      assertNotNull(result);
      verify(responseTooManyRequests, times(1)).body();
      verify(responseOK, times(2)).body();

    } catch (Exception e) {
      fail();
    }
  }

  @Test
  void overrideRateLimitForUser() {
    try {
      matrixHttpClient.overrideRateLimitForUser("user", 0, 0, accessToken);
    } catch (Exception e) {
      fail();
    }
    verify(responseOK, times(1)).body();

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString()))
                      .thenReturn(responseNotOK);
    try {
      matrixHttpClient.overrideRateLimitForUser("user", 0, 0, accessToken);
      fail();
    } catch (Exception e) {
      // Expected
    }
  }

  @Test
  void getOverriddenRateLimitForUser() {
    try {
      matrixHttpClient.getOverriddenRateLimitForUser("user", accessToken);
    } catch (Exception e) {
      fail();
    }
    verify(responseOK, times(1)).body();

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(anyString(), anyString())).thenReturn(responseNotOK);
    try {
      matrixHttpClient.getOverriddenRateLimitForUser("user", accessToken);
      fail();
    } catch (Exception e) {
      // Expected
    }
  }

  @Test
  void getUser() {
    when(responseOK.body()).thenReturn("""
        {
          "name": "@ali:matrix.exo.tn",
          "admin": false,
          "deactivated": false,
          "locked": false,
          "shadow_banned": false,
          "creation_ts": 1742995890,
          "appservice_id": null,
          "consent_server_notice_sent": null,
          "consent_version": null,
          "consent_ts": null,
          "user_type": null,
          "is_guest": false,
          "displayname": "Ali Hamdi",
          "avatar_url": null,
          "threepids": [
            {
              "medium": "email",
              "address": "ali@exo.com",
              "validated_at": 1745230543328,
              "added_at": 1745230543328
            }
          ],
          "external_ids": [],
          "erased": false,
          "last_seen_ts": 1754208683122
        }""");
    try {
      String response = matrixHttpClient.getUser("user", accessToken);
      assertNotNull(response);
    } catch (IOException | InterruptedException e) {
      fail();
    }

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(anyString(), anyString())).thenReturn(responseNotOK);
    try {
      matrixHttpClient.getUser("user", accessToken);
      fail();
    } catch (Exception e) {
      // sucess
    }
  }

  @Test
  void getEventById() {
    when(responseOK.body()).thenReturn("""
        {
          "content": {
            "body": "This is an example text message",
            "format": "org.matrix.custom.html",
            "formatted_body": "<b>This is an example text message</b>",
            "msgtype": "m.text"
          },
          "event_id": "$143273582443PhrSn:example.org",
          "origin_server_ts": 1432735824653,
          "room_id": "!636q39766251:matrix.org",
          "sender": "@example:example.org",
          "type": "m.room.message",
          "unsigned": {
            "age": 1234,
            "membership": "join"
          }
        }
        """);
    MatrixMessage response;
    try {
      response = matrixHttpClient.getEventById("eventId", "roomId", accessToken);
      assertNotNull(response);
    } catch (Exception e) {
      fail();
    }

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpGetRequest(anyString(), anyString())).thenReturn(responseNotOK);
    try {
      matrixHttpClient.getEventById("eventId", "roomId", accessToken);
      fail();
    } catch (Exception e) {
      // sucess
    }

  }

  /**
   * A space room stored without its server part is read with it, a room
   * version 12 id as is.
   */
  @Test
  void getEventByIdTargetsTheFullRoomIdOfEachStoredShape() throws Exception {
    // GET /rooms/{roomId}/event/{eventId} on matrixdotorg/synapse:v1.165.0, in the room version 12 room ROOM_V12_ID
    String roomV12Event = """
        {"age":94,"content":{"body":"text","msgtype":"m.text"},"event_id":"$yQrji51h9B9yOwszVe6qJHwBHeGXBdE3eLIYSYrR8oE",\
        "origin_server_ts":1795030259749,"room_id":"!-GWecwzq27coEHKwQSgJnr2PzFDU_Pm6opoUwNkL_s8","sender":"@probe:matrix.exo.com",\
        "type":"m.room.message","unsigned":{"age":94,"membership":"join","transaction_id":"probe-1795030259"},\
        "user_id":"@probe:matrix.exo.com"}""";
    // the same response for a room created before room version 12
    String legacyRoomEvent = roomV12Event.replace(ROOM_V12_ID, "!legacyRoom:matrix.exo.com");
    when(responseOK.body()).thenReturn(legacyRoomEvent, roomV12Event);

    MatrixMessage legacyRoomMessage = matrixHttpClient.getEventById("eventId", "!legacyRoom", accessToken);
    MatrixMessage roomV12Message = matrixHttpClient.getEventById("eventId", ROOM_V12_ID, accessToken);

    String roomsPath = "http://matrix:8008/_matrix/client/v3/rooms/";
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpGetRequest(eq(roomsPath + "!legacyRoom:matrix.exo.com/event/eventId"),
                                                                  anyString()));
    MATRIX_HTTP_HELPER.verify(() -> HTTPHelper.sendHttpGetRequest(eq(roomsPath + ROOM_V12_ID + "/event/eventId"), anyString()));
    assertEquals("!legacyRoom:matrix.exo.com", legacyRoomMessage.getRoomId());
    assertEquals(ROOM_V12_ID, roomV12Message.getRoomId());
    assertEquals("text", roomV12Message.getMessageContent());
  }

  @Test
  void invalidateAccessToken() {
    try {
      boolean result = matrixHttpClient.invalidateAccessToken("accessTokenString");
      assertTrue(result);
    } catch (Exception e) {
      fail();
    }

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString())).thenReturn(responseNotOK);

    try {
      matrixHttpClient.invalidateAccessToken("accessTokenString");
      fail();
    } catch (Exception e) {
      // Expected
    }
  }


  @Test
  void testInviteUserToRoom() {
    boolean result = matrixHttpClient.inviteUserToRoom("roomIdentifier", "@user:matrix.meeds.tn", "Welcome to the room", accessToken);
    assertTrue(result);

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString())).thenReturn(responseNotOK);

    result = matrixHttpClient.inviteUserToRoom("roomIdentifier", "@user:matrix.meeds.tn", "Welcome to the room", accessToken);
    assertFalse(result);
  }

  @Test
  void testKickUserFromRoom() {
    boolean result = matrixHttpClient.kickUserFromRoom("roomIdentifier", "@user:matrix.meeds.tn", "Welcome to the room", accessToken);
    assertTrue(result);

    MATRIX_HTTP_HELPER.when(() -> HTTPHelper.sendHttpPostRequest(anyString(), anyString(), anyString())).thenReturn(responseNotOK);

    result = matrixHttpClient.kickUserFromRoom("roomIdentifier", "@user:matrix.meeds.tn", "Welcome to the room", accessToken);
    assertFalse(result);
  }
}
