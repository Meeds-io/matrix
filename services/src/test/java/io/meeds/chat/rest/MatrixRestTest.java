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
package io.meeds.chat.rest;

import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_JWT_SECRET;
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_SERVER_NAME;
import static io.meeds.chat.service.utils.MatrixConstants.USER_MATRIX_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.net.http.HttpTimeoutException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.exoplatform.commons.ObjectAlreadyExistsException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureWebMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import com.fasterxml.jackson.core.json.JsonReadFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.exoplatform.commons.api.notification.model.UserSetting;
import org.exoplatform.commons.api.notification.service.setting.UserSettingService;
import org.exoplatform.commons.api.notification.service.storage.NotificationService;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.identity.provider.SpaceIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.service.LinkProvider;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.social.rest.api.EntityBuilder;
import org.exoplatform.social.rest.api.RestUtils;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.meeds.chat.entity.RoomStatus;
import io.meeds.chat.model.ChatSearchResult;
import io.meeds.chat.model.Room;
import io.meeds.chat.service.ChatNotificationService;
import io.meeds.chat.service.MatrixService;
import io.meeds.chat.service.MatrixSynchronizationService;
import io.meeds.chat.service.utils.MatrixException;
import io.meeds.chat.service.utils.MatrixRoomIdUtils;
import io.meeds.chat.service.utils.MatrixUnauthorizedException;
import io.meeds.chat.service.model.ChatSettingsEntity;
import io.meeds.chat.service.model.LastMessage;
import io.meeds.chat.service.model.Member;
import io.meeds.chat.service.model.Presence;
import io.meeds.chat.service.model.RoomEntity;
import io.meeds.chat.service.model.RoomList;
import io.meeds.chat.service.model.SpaceTemplateSetting;
import io.meeds.chat.service.MatrixAgentPusherService;
import io.meeds.pwa.service.PwaNotificationService;
import io.meeds.spring.web.security.PortalAuthenticationManager;
import io.meeds.spring.web.security.WebSecurityConfiguration;

import jakarta.servlet.Filter;
import jakarta.servlet.ServletException;
import lombok.SneakyThrows;

@SpringBootTest(classes = { MatrixRest.class, PortalAuthenticationManager.class })
@ContextConfiguration(classes = { WebSecurityConfiguration.class })
@AutoConfigureWebMvc
@AutoConfigureMockMvc(addFilters = false)
@ExtendWith(MockitoExtension.class)
class MatrixRestTest {

  private static final String          SIMPLE_USER   = "user";

  private static final String          ADMIN_USER    = "admin";

  private static final String          TEST_PASSWORD = "testPassword";

  private static final String          REST_PATH     = "/matrix";     // NOSONAR

  private static final String          AGENT_PUSHKEY = "bGVh.bWFj";

  private static final String          PUSH_SECRET   = "ThisIsASampleJWTTokenFoeTestingPurposes";

  /** The values the push tests send as {@code Accept}, none included. */
  private static final String[]        ACCEPT_HEADERS = { null, "*/*", "text/plain", "application/json", "application/xml" };

  static final ObjectMapper            OBJECT_MAPPER;

  @Autowired
  private SecurityFilterChain          filterChain;

  @Autowired
  private WebApplicationContext        context;

  @MockitoBean
  private SpaceService                 spaceService;

  @MockitoBean
  private MatrixService                matrixService;

  @MockitoBean
  private MatrixSynchronizationService matrixSynchronizationService;

  @MockitoBean
  private IdentityManager              identityManager;

  @MockitoBean
  private ResourceBundleService        resourceBundleService;

  @MockitoBean
  private NotificationService          notificationService;

  @MockitoBean
  private ChatNotificationService      chatNotificationService;

  @MockitoBean
  PwaNotificationService               pwaNotificationService;

  @MockitoBean
  private MatrixAgentPusherService     agentPusherService;

  MockedStatic<LinkProvider>           LINK_PROVIDER;

  MockedStatic<RestUtils>              REST_UTILS;

  MockedStatic<EntityBuilder>          ENTITY_BUILDER;

  private MockMvc                      mockMvc;

  static {
    // Workaround when Jackson is defined in shared library with different
    // version and without artifact jackson-datatype-jsr310
    OBJECT_MAPPER = JsonMapper.builder()
                              .configure(JsonReadFeature.ALLOW_MISSING_VALUES, true)
                              .configure(SerializationFeature.FAIL_ON_EMPTY_BEANS, false)
                              .build();
    OBJECT_MAPPER.registerModule(new JavaTimeModule());
  }

  @BeforeEach
  public void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters(filterChain.getFilters().toArray(new Filter[0])).build();
    PropertyManager.setProperty(MATRIX_SERVER_NAME, "matrix.meeds.tn");

    LINK_PROVIDER = mockStatic(LinkProvider.class);
    REST_UTILS = mockStatic(RestUtils.class);
    ENTITY_BUILDER = mockStatic(EntityBuilder.class);
  }

  @AfterEach
  void tearDown() {
    LINK_PROVIDER.close();
    REST_UTILS.close();
    ENTITY_BUILDER.close();
  }

  @Test
  public void testProcessRooms() throws Exception {
    RoomEntity roomEntity1 = createRoomEntity(1);
    roomEntity1.setSpaceId(1L);
    RoomEntity roomEntity2 = createRoomEntity(2);
    roomEntity2.setSpaceId(2L);
    RoomEntity roomEntity3 = createRoomEntity(3);
    roomEntity3.setSpaceId(3L);
    Room room1 = new Room();
    room1.setRoomId("!testRoom1:matrix.meeds.tn");
    room1.setSpaceId(1L);
    room1.setStatus(RoomStatus.ENABLED.name());
    Room room2 = new Room();
    room2.setRoomId("!testRoom2:matrix.meeds.tn");
    room2.setSpaceId(2L);
    room2.setStatus(RoomStatus.ENABLED.name());
    Room room3 = new Room();
    room3.setRoomId("!testRoom3:matrix.meeds.tn");
    room3.setSpaceId(3L);
    room3.setStatus(RoomStatus.ENABLED.name());

    when(matrixService.getById("!testRoom1:matrix.meeds.tn", true)).thenReturn(room1);
    when(matrixService.getById("!testRoom1")).thenReturn(room1);
    when(matrixService.getById("!testRoom2:matrix.meeds.tn", true)).thenReturn(room2);
    when(matrixService.getById("!testRoom2")).thenReturn(room2);
    when(matrixService.getById("!testRoom3:matrix.meeds.tn", true)).thenReturn(room3);
    when(matrixService.getById("!testRoom3")).thenReturn(room3);
    Space space1 = new Space();
    space1.setDisplayName("Space of Heroes 1");
    space1.setAvatarUrl("/Url/Of/Avatar.png");
    space1.setMembers(new String[] { "user1", "user2" });
    when(spaceService.getSpaceById("1")).thenReturn(space1);
    when(matrixService.getRoomBySpaceId(1L)).thenReturn(room1);
    Space space2 = new Space();
    space2.setDisplayName("Space of Heroes 2");
    space2.setAvatarUrl("/Url/Of/Avatar.png");
    space2.setMembers(new String[] { "user1", "user2" });
    when(spaceService.getSpaceById("2")).thenReturn(space2);
    when(matrixService.getRoomBySpaceId(2L)).thenReturn(room2);
    Space space3 = new Space();
    space3.setDisplayName("Space of Heroes 3");
    space3.setAvatarUrl("/Url/Of/Avatar.png");
    space3.setMembers(new String[] { "user1", "user2" });
    when(spaceService.getSpaceById("3")).thenReturn(space3);
    when(matrixService.getRoomBySpaceId(3L)).thenReturn(room3);

    RoomEntity privateRoomEntity1 = createRoomEntity(4);
    privateRoomEntity1.setDirectChat(true);
    Room privateRoom1 = new Room();
    privateRoom1.setRoomId("!testRoom4:matrix.meeds.tn");
    privateRoom1.setSpaceId(null);
    privateRoom1.setFirstParticipant(SIMPLE_USER);
    privateRoom1.setSecondParticipant("user2");
    privateRoom1.setStatus(RoomStatus.ENABLED.name());
    createUserIdentity("user2");
    when(matrixService.getById("!testRoom4:matrix.meeds.tn", true)).thenReturn(privateRoom1);
    when(matrixService.getById("!testRoom4")).thenReturn(privateRoom1);

    RoomList roomsList = new RoomList();
    roomsList.setTotalUnreadMessages(5);
    roomsList.setRooms(List.of(roomEntity1, roomEntity2, privateRoomEntity1));
    when(matrixService.canAccess(any(Room.class), eq(SIMPLE_USER))).thenReturn(true);

    when(spaceService.getMemberSpacesIds(SIMPLE_USER,
                                         0,
                                         -1)).thenReturn(new ArrayList<>(List.of(new String[] { "1", "2", "3" })));
    ResultActions response = mockMvc.perform(post(REST_PATH + "/processRooms").with(simpleUser())
                                                                              .contentType(MediaType.APPLICATION_JSON)
                                                                              .content(asJsonString(roomsList)));
    response.andExpect(status().isOk());
    response.andExpect(content().contentType(MediaType.APPLICATION_JSON));
    // we should have roomEntity3 inside the response RoomList
    RoomList expectedRoomList = fromJsonString(response.andReturn().getResponse().getContentAsString(), RoomList.class);
    assertNotNull(expectedRoomList);
    assertNotNull(expectedRoomList.getRooms());
    assertEquals(4, expectedRoomList.getRooms().size());
    assertEquals(5, expectedRoomList.getTotalUnreadMessages());

    //
    Room room = new Room();
    room.setSpaceId(null);
    room.setFirstParticipant("root");
    room.setSecondParticipant("user");
    createUserIdentity("root");

    ResultActions response1 = mockMvc.perform(post(REST_PATH + "/processRooms").with(simpleUser())
                                                                               .contentType(MediaType.APPLICATION_JSON)
                                                                               .content(asJsonString(roomsList)));
    response1.andExpect(status().isOk());
  }

  /**
   * The processed list holds the rooms the user can access, and the unread total
   * counts their messages only.
   */
  @Test
  void processRoomsLeavesOutARoomTheUserCannotAccess() throws Exception {
    Room accessibleRoom = new Room();
    accessibleRoom.setRoomId("!testRoom1:matrix.meeds.tn");
    accessibleRoom.setSpaceId(1L);
    accessibleRoom.setStatus(RoomStatus.ENABLED.name());
    Room refusedRoom = new Room();
    refusedRoom.setRoomId("!testRoom2:matrix.meeds.tn");
    refusedRoom.setSpaceId(2L);
    refusedRoom.setStatus(RoomStatus.ENABLED.name());
    when(matrixService.getById("!testRoom1:matrix.meeds.tn", true)).thenReturn(accessibleRoom);
    when(matrixService.getById("!testRoom2:matrix.meeds.tn", true)).thenReturn(refusedRoom);
    when(matrixService.canAccess(accessibleRoom, SIMPLE_USER)).thenReturn(true);
    when(matrixService.canAccess(refusedRoom, SIMPLE_USER)).thenReturn(false);
    Space space = new Space();
    space.setId(1);
    space.setDisplayName("Space of Heroes");
    space.setMembers(new String[0]);
    when(spaceService.getSpaceById(1L)).thenReturn(space);

    RoomList roomsList = new RoomList();
    roomsList.setTotalUnreadMessages(6);
    roomsList.setRooms(List.of(createRoomEntity(1), createRoomEntity(2), createRoomEntity(3)));
    MockHttpServletResponse response = mockMvc.perform(post(REST_PATH + "/processRooms").with(simpleUser())
                                                                                        .contentType(MediaType.APPLICATION_JSON)
                                                                                        .content(asJsonString(roomsList)))
                                              .andExpect(status().isOk())
                                              .andReturn()
                                              .getResponse();
    RoomList processedRooms = fromJsonString(response.getContentAsString(), RoomList.class);
    assertNotNull(processedRooms);
    assertEquals(List.of("!testRoom1:matrix.meeds.tn"), processedRooms.getRooms().stream().map(RoomEntity::getId).toList());
    // 6 unread, of which 2 and 3 are in the rooms left out
    assertEquals(1, processedRooms.getTotalUnreadMessages());
  }

  private void createUserIdentity(String userName) {
    Identity identity = new Identity();
    identity.setRemoteId(userName);
    identity.setId("1");
    Profile profile = new Profile();
    profile.setAvatarUrl("/avatar/of/root");
    profile.setProperty("firstName", userName);
    profile.setProperty("lastName", "The king");
    identity.setProfile(profile);
    when(identityManager.getOrCreateUserIdentity(userName)).thenReturn(identity);
  }

  private RoomEntity createRoomEntity(int index) {
    RoomEntity room = new RoomEntity();
    room.setId("!testRoom" + index + ":matrix.meeds.tn");
    room.setAvatarUrl("/avatar/" + index);
    room.setName("Chat number " + index);
    Member root = new Member("1", "userId", "matrixId", "root", "/user/avatar" + 1, System.currentTimeMillis());
    Member user = new Member("2", "userId", "matrixId", "user", "/user/avatar" + 2, System.currentTimeMillis());
    room.setMembers(Arrays.asList(user, root));
    room.setUnreadMessages(index);
    room.setPresence("online");
    room.setTopic("No topic");
    room.setUpdated(System.currentTimeMillis());
    LastMessage lastMessage = new LastMessage();
    lastMessage.setContent("This is a new message");
    lastMessage.setSender("@root:matrix.meeds.tn");
    room.setLastMessage(lastMessage);
    room.setStatus(RoomStatus.ENABLED.name());
    return room;
  }

  private RequestPostProcessor simpleUser() {
    return user(SIMPLE_USER).password(TEST_PASSWORD).authorities(new SimpleGrantedAuthority("users"));
  }

  private RequestPostProcessor adminUser() {
    return user(SIMPLE_USER).password(TEST_PASSWORD).authorities(new SimpleGrantedAuthority("administrators"));
  }

  @SneakyThrows
  public static String asJsonString(final Object obj) {
    return OBJECT_MAPPER.writeValueAsString(obj);
  }

  @Test
  void searchMessagesRequiresQuery() throws Exception {
    // Missing the required "query" parameter -> 400 Bad Request
    mockMvc.perform(get(REST_PATH + "/search").with(simpleUser()).contentType(MediaType.APPLICATION_JSON))
           .andExpect(status().isBadRequest());
  }

  @Test
  void searchMessagesEnrichesResultsWithConversationAvatar() throws Exception {
    // One hit in a space room (enriched with an avatar) and one in an unresolvable
    // room (getById -> null, left without an avatar): exercises both branches of the
    // avatar-enrichment loop added for the unified-search cards.
    ChatSearchResult spaceHit = new ChatSearchResult();
    spaceHit.setConversationId("!searchRoom1");
    spaceHit.setText("hello from the space room");
    ChatSearchResult orphanHit = new ChatSearchResult();
    orphanHit.setConversationId("!orphanRoom");
    orphanHit.setText("hello from a gone room");

    when(matrixService.searchChatMessages(eq(SIMPLE_USER), eq("hello"), isNull(), anyInt())).thenReturn(List.of(spaceHit,
                                                                                                               orphanHit));

    Room spaceRoom = new Room();
    spaceRoom.setRoomId("!searchRoom1:matrix.meeds.tn");
    spaceRoom.setSpaceId(1L);
    spaceRoom.setStatus(RoomStatus.ENABLED.name());
    when(matrixService.getById("!searchRoom1", true)).thenReturn(spaceRoom);
    when(matrixService.getById("!searchRoom1:matrix.meeds.tn", true)).thenReturn(spaceRoom);
    when(matrixService.getRoomBySpaceId(1L)).thenReturn(spaceRoom);
    when(matrixService.getById("!orphanRoom", true)).thenReturn(null);
    Space space = new Space();
    space.setDisplayName("Space of Heroes 1");
    space.setAvatarUrl("/Url/Of/Avatar.png");
    space.setMembers(new String[] { "user1", "user2" });
    when(spaceService.getSpaceById("1")).thenReturn(space);

    ResultActions response = mockMvc.perform(get(REST_PATH + "/search").with(simpleUser())
                                                                       .contentType(MediaType.APPLICATION_JSON)
                                                                       .param("query", "hello"));
    response.andExpect(status().isOk());
    List<?> results = fromJsonString(response.andReturn().getResponse().getContentAsString(), List.class);
    assertNotNull(results);
    assertEquals(2, results.size());
  }

  @Test
  void updatePresenceStatus() throws Exception {
    Presence presence = new Presence();
    presence.setPresence("online");
    presence.setStatusMessage("I am available");
    presence.setUserIdOnMatrix("@user:matrix.meeds.tn");
    when(matrixService.updateUserPresence(anyString(), anyString(), anyString())).thenReturn(presence.getPresence());

    ResultActions response = mockMvc.perform(put(REST_PATH + "/setStatus").with(simpleUser())
                                                                          .contentType(MediaType.APPLICATION_JSON)
                                                                          .content(asJsonString(presence)));
    response.andExpect(status().isOk());
    response.andExpect(content().string("online"));
  }

  @Test
  void getRoomById() throws Exception {
    String roomId = "!testRoomIdentifier:matrix.meeds.tn";
    ResultActions response = mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser())
                                                                         .contentType(MediaType.APPLICATION_JSON)
                                                                         .param("roomId", roomId));
    response.andExpect(status().isNotFound());

    Room room = new Room();
    room.setRoomId(roomId);
    room.setSpaceId(1L);

    Space space = new Space();
    space.setAvatarUrl("/avatar/of/the/space");
    space.setDisplayName("Test space");
    when(spaceService.getSpaceById("1")).thenReturn(space);
    when(matrixService.getById(roomId)).thenReturn(room);
    when(matrixService.canAccess(eq(room), anyString())).thenReturn(true);

    ResultActions response1 = mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser())
                                                                          .contentType(MediaType.APPLICATION_JSON)
                                                                          .param("roomId", roomId));
    response1.andExpect(status().isOk())
             .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
  }

  /**
   * A room the platform has no enabled chat room for, and a room the user
   * cannot access, are answered 404, and any other room 200 with the room.
   */
  @Test
  void getRoomByIdAnswersNotFoundForAnUnknownRoomAndWithoutAccessAndOkOtherwise() throws Exception {
    String unknownRoomId = "!unknownRoom:matrix.meeds.tn";
    String refusedRoomId = "!refusedRoom:matrix.meeds.tn";
    String accessibleRoomId = "!accessibleRoom:matrix.meeds.tn";
    Room refusedRoom = new Room();
    refusedRoom.setRoomId(refusedRoomId);
    refusedRoom.setSpaceId(1L);
    when(matrixService.getById(refusedRoomId)).thenReturn(refusedRoom);
    when(matrixService.canAccess(refusedRoom, SIMPLE_USER)).thenReturn(false);
    Room accessibleRoom = new Room();
    accessibleRoom.setRoomId(accessibleRoomId);
    accessibleRoom.setSpaceId(1L);
    when(matrixService.getById(accessibleRoomId)).thenReturn(accessibleRoom);
    when(matrixService.getById(accessibleRoomId, true)).thenReturn(accessibleRoom);
    when(matrixService.canAccess(accessibleRoom, SIMPLE_USER)).thenReturn(true);

    mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser()).param("roomId", unknownRoomId))
           .andExpect(status().isNotFound());
    verify(matrixService, never()).canAccess(nullable(Room.class), anyString());

    mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser()).param("roomId", refusedRoomId))
           .andExpect(status().isNotFound());
    verify(matrixService).canAccess(refusedRoom, SIMPLE_USER);
    mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser()).param("roomId", accessibleRoomId))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.id").value(accessibleRoomId));
  }

  /**
   * The id returned to the web client is the one Synapse knows: a room version
   * 12 id (MSC4291) has no server part and is returned unchanged, a space room
   * stored without its server part gets it back.
   */
  @Test
  void getRoomByIdReturnsTheFullRoomIdOfEachStoredShape() throws Exception {
    // A room id returned by createRoom on matrixdotorg/synapse:v1.165.0 (default room version 12)
    String roomV12Id = "!-GWecwzq27coEHKwQSgJnr2PzFDU_Pm6opoUwNkL_s8";
    String legacyRoomId = "!legacyRoom";
    Space space = new Space();
    space.setDisplayName("Test space");
    when(spaceService.getSpaceById("1")).thenReturn(space);
    when(matrixService.canAccess(any(Room.class), anyString())).thenReturn(true);
    for (String storedRoomId : new String[] { roomV12Id, legacyRoomId }) {
      Room room = new Room();
      room.setRoomId(storedRoomId);
      room.setSpaceId(1L);
      when(matrixService.getById(storedRoomId)).thenReturn(room);
      when(matrixService.getById(MatrixRoomIdUtils.toFullRoomId(storedRoomId), true)).thenReturn(room);
    }

    mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser()).param("roomId", roomV12Id))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.id").value(roomV12Id));
    mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser()).param("roomId", legacyRoomId))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.id").value(legacyRoomId + ":matrix.meeds.tn"));
  }

  @Test
  void getDirectMessagingRoom() throws Exception {
    String roomId = "!testRoomIdentifier:matrix.meeds.tn";
    ResultActions response = mockMvc.perform(get(REST_PATH + "/dmRoom").with(simpleUser())
                                                                       .contentType(MediaType.APPLICATION_JSON)
                                                                       .param("firstParticipant", SIMPLE_USER)
                                                                       .param("secondParticipant", "userTwo"));
    response.andExpect(status().isNotFound());

    Room room = new Room();
    room.setRoomId(roomId);
    room.setSpaceId(null);
    room.setFirstParticipant(SIMPLE_USER);
    room.setSecondParticipant("userTwo");
    when(matrixService.getDirectMessagingRoom(eq(SIMPLE_USER), eq("userTwo"))).thenReturn(room);
    when(matrixService.getDirectMessagingRoom(eq("userTwo"), eq(SIMPLE_USER))).thenReturn(room);
    ResultActions response1 = mockMvc.perform(get(REST_PATH + "/dmRoom").with(simpleUser())
                                                                        .contentType(MediaType.APPLICATION_JSON)
                                                                        .param("firstParticipant", SIMPLE_USER)
                                                                        .param("secondParticipant", "userTwo"));
    response1.andExpect(status().isOk())
             .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    mockMvc.perform(get(REST_PATH + "/dmRoom").with(simpleUser())
                                              .param("firstParticipant", "userTwo")
                                              .param("secondParticipant", SIMPLE_USER))
           .andExpect(status().isOk());
  }

  /**
   * The room of two users is read by one of them: any other user is refused.
   */
  @Test
  void getDirectMessagingRoomRefusesAUserWhoIsNotAParticipant() throws Exception {
    Room room = new Room();
    room.setRoomId("!testRoomIdentifier:matrix.meeds.tn");
    room.setFirstParticipant("userOne");
    room.setSecondParticipant("userTwo");
    when(matrixService.getDirectMessagingRoom("userOne", "userTwo")).thenReturn(room);
    for (String secondParticipant : new String[] { "userTwo", "userThree" }) {
      mockMvc.perform(get(REST_PATH + "/dmRoom").with(simpleUser())
                                                .param("firstParticipant", "userOne")
                                                .param("secondParticipant", secondParticipant))
             .andExpect(status().isForbidden())
             .andExpect(status().reason("Only a participant can get a direct messaging room"));
    }
    verify(matrixService, never()).getDirectMessagingRoom(anyString(), anyString());
  }

  /**
   * A private chat room is recorded for a participant only, between two
   * different users, with a room id: the service then checks the room on the
   * chat server and refuses it, or the platform already records it.
   */
  @Test
  void createDirectMessagingRoom() throws Exception {
    when(matrixService.loadChatSettings()).thenReturn(new ChatSettingsEntity(true, true, true, List.of()));
    Room room = new Room();
    room.setRoomId("!dm:matrix.meeds.tn");
    room.setFirstParticipant(SIMPLE_USER);
    room.setSecondParticipant("userTwo");
    Room createdRoom = new Room();
    createdRoom.setRoomId(room.getRoomId());
    createdRoom.setFirstParticipant(SIMPLE_USER);
    createdRoom.setSecondParticipant("userTwo");
    createdRoom.setStatus(RoomStatus.ENABLED.name());
    when(matrixService.createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER))).thenReturn(createdRoom);
    when(matrixService.getById("!dm:matrix.meeds.tn", true)).thenReturn(createdRoom);
    createUserIdentity("userTwo");

    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "userTwo").andExpect(status().isOk());
    createDirectMessagingRoom("!dm:matrix.meeds.tn", "userTwo", SIMPLE_USER).andExpect(status().isOk());
    verify(matrixService, times(2)).createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER));

    createDirectMessagingRoom(" ", SIMPLE_USER, "userTwo").andExpect(status().isBadRequest());
    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, " ").andExpect(status().isBadRequest());
    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, SIMPLE_USER).andExpect(status().isBadRequest());
    createDirectMessagingRoom("!dm:matrix.meeds.tn", "userOne", "userTwo")
                                                                          .andExpect(status().isForbidden())
                                                                          .andExpect(status().reason("Only a participant can record a direct messaging room"));
    verify(matrixService, times(2)).createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER));

    doThrow(new IllegalAccessException("The room is not a direct messaging room of these two users")).when(matrixService)
                                                                                                    .createDirectMessagingRoom(any(Room.class),
                                                                                                                               eq(SIMPLE_USER));
    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "userTwo")
                                                                            .andExpect(status().isForbidden())
                                                                            .andExpect(status().reason("The room is not a direct messaging room of these two users"));
    doThrow(new ObjectAlreadyExistsException("already recorded")).when(matrixService)
                                                                 .createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER));
    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "userTwo").andExpect(status().isConflict());
    when(matrixService.loadChatSettings()).thenReturn(new ChatSettingsEntity(true, false, true, List.of()));
    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "userTwo").andExpect(status().isForbidden());
  }

  /**
   * A record answers 503 when the chat server could not be asked about the room,
   * and 500 on any other failure, without the text of the exception.
   */
  @Test
  void createDirectMessagingRoomAnswers503WhenTheChatServerCannotBeAsked() throws Exception {
    when(matrixService.loadChatSettings()).thenReturn(new ChatSettingsEntity(true, true, true, List.of()));
    String notRecorded = "The direct messaging room could not be recorded";
    for (Exception failure : List.of(new HttpTimeoutException("timed out"),
                                     new MatrixException("unavailable"),
                                     new MatrixUnauthorizedException("rejected"),
                                     new InterruptedException("interrupted"))) {
      doThrow(failure).when(matrixService).createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER));
      createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "userTwo").andExpect(status().isServiceUnavailable())
                                                                              .andExpect(status().reason(notRecorded));
      assertEquals(failure instanceof InterruptedException, Thread.interrupted(), failure.toString());
    }

    doThrow(new IllegalStateException("not saved")).when(matrixService).createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER));
    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "userTwo").andExpect(status().isInternalServerError())
                                                                            .andExpect(status().reason(notRecorded));

    // the room is recorded, its answer can't be built
    Room recordedRoom = new Room();
    recordedRoom.setRoomId("!dm:matrix.meeds.tn");
    doReturn(recordedRoom).when(matrixService).createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER));
    when(matrixService.getById("!dm:matrix.meeds.tn", true)).thenThrow(new MatrixException("answer not built"));
    ServletException notAnswered = assertThrows(ServletException.class,
                                                () -> createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "userTwo"));
    assertEquals("answer not built", notAnswered.getRootCause().getMessage());
  }

  /**
   * A user signed in under another case of their name records and reads their
   * private chat, under the names the platform stores.
   */
  @Test
  void aUserSignedInUnderAnotherCaseRecordsAndReadsTheirPrivateChat() throws Exception {
    String signedInName = SIMPLE_USER.toUpperCase();
    Room dm = stubPrivateChatOfUserSignedInAs(signedInName);
    when(matrixService.createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER))).thenReturn(dm);
    when(matrixService.getDirectMessagingRoom(SIMPLE_USER, "userTwo")).thenReturn(dm);
    RequestPostProcessor signedInUser = signedInAs(signedInName);

    for (String participant : List.of(SIMPLE_USER, signedInName)) {
      Room room = new Room();
      room.setRoomId("!dm:matrix.meeds.tn");
      room.setFirstParticipant(participant);
      room.setSecondParticipant("userTwo");
      mockMvc.perform(post(REST_PATH).with(signedInUser).contentType(MediaType.APPLICATION_JSON).content(asJsonString(room)))
             .andExpect(status().isOk());
      mockMvc.perform(get(REST_PATH + "/dmRoom").with(signedInUser)
                                                .param("firstParticipant", participant)
                                                .param("secondParticipant", "userTwo"))
             .andExpect(status().isOk())
             .andExpect(jsonPath("$.id").value("!dm:matrix.meeds.tn"));
    }
    verify(matrixService, times(2)).createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER));

    // the private chat of two other users is not theirs
    mockMvc.perform(get(REST_PATH + "/dmRoom").with(signedInUser)
                                              .param("firstParticipant", "userOne")
                                              .param("secondParticipant", "userTwo"))
           .andExpect(status().isForbidden());
  }

  /**
   * The lists and the answers about a room hold the private chat of a user
   * signed in under another case of their name.
   */
  @Test
  void aUserSignedInUnderAnotherCaseReadsTheirPrivateChatInTheLists() throws Exception {
    String signedInName = SIMPLE_USER.toUpperCase();
    Room dm = stubPrivateChatOfUserSignedInAs(signedInName);
    when(matrixService.getMatrixDMRoomsOfUser(SIMPLE_USER)).thenReturn(List.of(dm));
    when(matrixService.canAccess(dm, SIMPLE_USER)).thenReturn(true);
    when(matrixService.getById("!dm")).thenReturn(dm);
    when(matrixService.getById("!dm:matrix.meeds.tn")).thenReturn(dm);
    RequestPostProcessor signedInUser = signedInAs(signedInName);

    mockMvc.perform(get(REST_PATH + "/dmRooms").with(signedInUser).param("user", signedInName))
           .andExpect(status().isOk())
           .andExpect(content().string("{\"@userTwo:matrix.meeds.tn\":[\"!dm:matrix.meeds.tn\"]}"));
    mockMvc.perform(get(REST_PATH + "/dmRooms").with(signedInUser).param("user", "userTwo")).andExpect(status().isForbidden());

    RoomEntity listedRoom = createRoomEntity(2);
    listedRoom.setId("!dm:matrix.meeds.tn");
    listedRoom.setDirectChat(true);
    RoomList roomList = new RoomList();
    roomList.setTotalUnreadMessages(2);
    roomList.setRooms(List.of(listedRoom));
    mockMvc.perform(post(REST_PATH + "/processRooms").with(signedInUser)
                                                     .contentType(MediaType.APPLICATION_JSON)
                                                     .content(asJsonString(roomList)))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.totalUnreadMessages").value(2))
           .andExpect(jsonPath("$.rooms[0].dmMemberId").value("userTwo"));

    mockMvc.perform(get(REST_PATH + "/byRoom").with(signedInUser).param("roomId", "!dm:matrix.meeds.tn"))
           .andExpect(status().isOk())
           .andExpect(content().string("idOfUserTwo"));
    mockMvc.perform(get(REST_PATH + "/byRoomId").with(signedInUser).param("roomId", "!dm:matrix.meeds.tn"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.dmMemberId").value("userTwo"));
  }

  /**
   * The mute of a space is read under the name the user signed in with, which it
   * is saved under: for a room of the list, for one the list misses, and for the
   * room asked by its id. The mute of a private chat is read under the stored
   * name.
   */
  @Test
  void aUserSignedInUnderAnotherCaseReadsTheMuteOfTheirSpaces() throws Exception {
    String signedInName = SIMPLE_USER.toUpperCase();
    Room dm = stubPrivateChatOfUserSignedInAs(signedInName);
    when(chatNotificationService.isPrivateRoomMutedForUser(SIMPLE_USER, "!dm:matrix.meeds.tn")).thenReturn(true);
    UserSetting userSetting = new UserSetting();
    for (long spaceId : List.of(1L, 2L)) {
      Space space = new Space();
      space.setId(spaceId);
      space.setMembers(new String[0]);
      when(spaceService.getSpaceById(spaceId)).thenReturn(space);
      Room spaceRoom = new Room();
      spaceRoom.setRoomId("!testRoom%s:matrix.meeds.tn".formatted(spaceId));
      spaceRoom.setSpaceId(spaceId);
      spaceRoom.setStatus(RoomStatus.ENABLED.name());
      when(matrixService.getById(spaceRoom.getRoomId())).thenReturn(spaceRoom);
      when(matrixService.getById(spaceRoom.getRoomId(), true)).thenReturn(spaceRoom);
      when(matrixService.getRoomBySpaceId(spaceId)).thenReturn(spaceRoom);
      when(matrixService.canAccess(spaceRoom, SIMPLE_USER)).thenReturn(true);
      when(matrixService.isChatAuthorizedForSpace(spaceId)).thenReturn(true);
      userSetting.addMutedSpace(spaceId);
    }
    when(matrixService.canAccess(dm, SIMPLE_USER)).thenReturn(true);
    when(spaceService.getMemberSpacesIds(SIMPLE_USER, 0, -1)).thenReturn(new ArrayList<>(List.of("1", "2")));
    UserSettingService userSettingService = mock(UserSettingService.class);
    when(userSettingService.get(signedInName)).thenReturn(userSetting);
    RequestPostProcessor signedInUser = signedInAs(signedInName);

    RoomEntity listedRoom = createRoomEntity(1);
    listedRoom.setSpaceId(1L);
    RoomEntity listedPrivateChat = createRoomEntity(2);
    listedPrivateChat.setId("!dm:matrix.meeds.tn");
    listedPrivateChat.setDirectChat(true);
    RoomList roomList = new RoomList();
    roomList.setRooms(List.of(listedRoom, listedPrivateChat));
    try (MockedStatic<CommonsUtils> commonsUtils = mockStatic(CommonsUtils.class)) {
      commonsUtils.when(() -> CommonsUtils.getService(UserSettingService.class)).thenReturn(userSettingService);
      mockMvc.perform(post(REST_PATH + "/processRooms").with(signedInUser)
                                                       .contentType(MediaType.APPLICATION_JSON)
                                                       .content(asJsonString(roomList)))
             .andExpect(status().isOk())
             .andExpect(jsonPath("$.rooms.length()").value(3))
             .andExpect(jsonPath("$.rooms[0].id").value("!testRoom2:matrix.meeds.tn"))
             .andExpect(jsonPath("$.rooms[0].muted").value(true))
             .andExpect(jsonPath("$.rooms[1].id").value("!testRoom1:matrix.meeds.tn"))
             .andExpect(jsonPath("$.rooms[1].muted").value(true))
             .andExpect(jsonPath("$.rooms[2].id").value("!dm:matrix.meeds.tn"))
             .andExpect(jsonPath("$.rooms[2].muted").value(true));
      mockMvc.perform(get(REST_PATH + "/byRoomId").with(signedInUser).param("roomId", "!testRoom1:matrix.meeds.tn"))
             .andExpect(status().isOk())
             .andExpect(jsonPath("$.muted").value(true));
    }
  }

  /**
   * The search, the read marker and the mute of a private chat take the stored
   * name of the user, as the chat list does.
   */
  @Test
  void aUserSignedInUnderAnotherCaseSearchesReadsAndMutesUnderTheirStoredName() throws Exception {
    String signedInName = SIMPLE_USER.toUpperCase();
    stubPrivateChatOfUserSignedInAs(signedInName);
    RequestPostProcessor signedInUser = signedInAs(signedInName);

    mockMvc.perform(get(REST_PATH + "/search").with(signedInUser).param("query", "hello")).andExpect(status().isOk());
    verify(matrixService).searchChatMessages(eq(SIMPLE_USER), eq("hello"), isNull(), anyInt());

    mockMvc.perform(post(REST_PATH + "/rooms/!dm:matrix.meeds.tn/read").with(signedInUser).param("eventId", "$evt"))
           .andExpect(status().isNoContent());
    verify(chatNotificationService).markRoomAsRead(SIMPLE_USER, "!dm:matrix.meeds.tn", "$evt", null);

    mockMvc.perform(post(REST_PATH + "/muteRoom").with(signedInUser).param("roomId", "!dm:matrix.meeds.tn"))
           .andExpect(status().isOk());
    verify(chatNotificationService).toggleMutePrivateRoom(SIMPLE_USER, "!dm:matrix.meeds.tn");
  }

  private Room stubPrivateChatOfUserSignedInAs(String signedInName) {
    when(matrixService.loadChatSettings()).thenReturn(new ChatSettingsEntity(true, true, true, List.of()));
    createUserIdentity(SIMPLE_USER);
    createUserIdentity("userTwo");
    Identity userTwo = identityManager.getOrCreateUserIdentity("userTwo");
    userTwo.setId("idOfUserTwo");
    userTwo.getProfile().setProperty(USER_MATRIX_ID, "userTwo");
    Identity user = identityManager.getOrCreateUserIdentity(SIMPLE_USER);
    when(identityManager.getOrCreateUserIdentity(signedInName)).thenReturn(user);
    Room dm = new Room();
    dm.setRoomId("!dm:matrix.meeds.tn");
    dm.setFirstParticipant(SIMPLE_USER);
    dm.setSecondParticipant("userTwo");
    dm.setStatus(RoomStatus.ENABLED.name());
    when(matrixService.getById("!dm:matrix.meeds.tn", true)).thenReturn(dm);
    return dm;
  }

  private static RequestPostProcessor signedInAs(String userName) {
    return user(userName).password(TEST_PASSWORD).authorities(new SimpleGrantedAuthority("users"));
  }

  /**
   * The two names of a recorded room are the ones the platform stores, whatever
   * the case of the request.
   */
  @Test
  void createDirectMessagingRoomRecordsTheStoredUserNames() throws Exception {
    when(matrixService.loadChatSettings()).thenReturn(new ChatSettingsEntity(true, true, true, List.of()));
    createUserIdentity(SIMPLE_USER);
    createUserIdentity("userTwo");
    Identity userTwo = identityManager.getOrCreateUserIdentity("userTwo");
    Identity user = identityManager.getOrCreateUserIdentity(SIMPLE_USER);
    when(identityManager.getOrCreateUserIdentity("USERTWO")).thenReturn(userTwo);
    when(identityManager.getOrCreateUserIdentity("USER")).thenReturn(user);
    Room createdRoom = new Room();
    createdRoom.setRoomId("!dm:matrix.meeds.tn");
    createdRoom.setStatus(RoomStatus.ENABLED.name());
    when(matrixService.createDirectMessagingRoom(any(Room.class), eq(SIMPLE_USER))).thenReturn(createdRoom);
    when(matrixService.getById("!dm:matrix.meeds.tn", true)).thenReturn(createdRoom);

    createDirectMessagingRoom("!dm:matrix.meeds.tn", "USER", "USERTWO").andExpect(status().isOk());
    ArgumentCaptor<Room> recorded = ArgumentCaptor.forClass(Room.class);
    verify(matrixService).createDirectMessagingRoom(recorded.capture(), eq(SIMPLE_USER));
    assertEquals(SIMPLE_USER, recorded.getValue().getFirstParticipant());
    assertEquals("userTwo", recorded.getValue().getSecondParticipant());

    // one user under two cases is not two users
    createDirectMessagingRoom("!dm:matrix.meeds.tn", SIMPLE_USER, "USER").andExpect(status().isBadRequest());
  }

  private ResultActions createDirectMessagingRoom(String roomId,
                                                  String firstParticipant,
                                                  String secondParticipant) throws Exception {
    Room room = new Room();
    room.setRoomId(roomId);
    room.setFirstParticipant(firstParticipant);
    room.setSecondParticipant(secondParticipant);
    return mockMvc.perform(post(REST_PATH).with(simpleUser())
                                          .contentType(MediaType.APPLICATION_JSON)
                                          .content(asJsonString(room)));
  }

  @Test
  void syncUsersAndSpaces() throws Exception {
    ResultActions response = mockMvc.perform(post(REST_PATH + "/sync").with(adminUser()).contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
    verify(matrixSynchronizationService, times(1)).synchronizeUsers();
    verify(matrixSynchronizationService, times(1)).synchronizeSpaces();
  }

  @Test
  void syncUsersAndSpacesRefusesGet() throws Exception {
    // A link opened from another site is a GET: it must neither start the
    // synchronization nor be answered as a success
    mockMvc.perform(get(REST_PATH + "/sync").with(adminUser()))
           .andExpect(status().isMethodNotAllowed());
    mockMvc.perform(get(REST_PATH + "/sync").with(adminUser()).contentType(MediaType.APPLICATION_JSON))
           .andExpect(status().isMethodNotAllowed());
    verify(matrixSynchronizationService, never()).synchronizeUsers();
    verify(matrixSynchronizationService, never()).synchronizeSpaces();
  }

  @Test
  void syncUsersAndSpacesRefusesNonJsonPost() throws Exception {
    // The content types a form of another site can send without a CORS
    // preflight, and a request with no content type at all
    mockMvc.perform(post(REST_PATH + "/sync").with(adminUser()).contentType(MediaType.APPLICATION_FORM_URLENCODED))
           .andExpect(status().isUnsupportedMediaType());
    mockMvc.perform(post(REST_PATH + "/sync").with(adminUser()).contentType(MediaType.MULTIPART_FORM_DATA))
           .andExpect(status().isUnsupportedMediaType());
    mockMvc.perform(post(REST_PATH + "/sync").with(adminUser()).contentType(MediaType.TEXT_PLAIN))
           .andExpect(status().isUnsupportedMediaType());
    mockMvc.perform(post(REST_PATH + "/sync").with(adminUser()))
           .andExpect(status().isUnsupportedMediaType());
    verify(matrixSynchronizationService, never()).synchronizeUsers();
    verify(matrixSynchronizationService, never()).synchronizeSpaces();
  }

  @Test
  void syncUsersAndSpacesStaysReservedToAdministrators() throws Exception {
    mockMvc.perform(post(REST_PATH + "/sync").with(simpleUser()).contentType(MediaType.APPLICATION_JSON))
           .andExpect(status().isForbidden());
    verify(matrixSynchronizationService, never()).synchronizeUsers();
    verify(matrixSynchronizationService, never()).synchronizeSpaces();
  }

  /**
   * A member, a manager or a super manager of an existing space gets its chat
   * room, or 404 when the space has none. Any other request is refused.
   */
  @Test
  void getMatrixRoomBySpaceId() throws Exception {
    ResultActions response = mockMvc.perform(get(REST_PATH).with(adminUser()).contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isBadRequest());

    // no space of that number
    when(spaceService.isSuperManager(SIMPLE_USER)).thenReturn(true);
    mockMvc.perform(get(REST_PATH).with(simpleUser()).param("spaceId", "9"))
           .andExpect(status().isForbidden())
           .andExpect(status().reason("Not allowed to access the chat of this space"));
    when(spaceService.isSuperManager(SIMPLE_USER)).thenReturn(false);

    Space space = new Space();
    space.setId(1);
    space.setAvatarUrl("/avatar/of/the/space");
    space.setDisplayName("Test space");
    space.setMembers(new String[0]);
    when(spaceService.getSpaceById("1")).thenReturn(space);
    Room room = new Room();
    room.setRoomId("!testRoom:matrix.meeds.tn");
    room.setSpaceId(1L);
    when(matrixService.getRoomBySpace(space)).thenReturn(room);

    // a user who cannot open the space
    mockMvc.perform(get(REST_PATH).with(simpleUser()).param("spaceId", "1"))
           .andExpect(status().isForbidden())
           .andExpect(status().reason("Not allowed to access the chat of this space"));
    verify(matrixService, never()).getRoomBySpace(space);

    when(spaceService.isMember(space, SIMPLE_USER)).thenReturn(true);
    mockMvc.perform(get(REST_PATH).with(simpleUser()).param("spaceId", "1"))
           .andExpect(status().isOk())
           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    when(matrixService.getRoomBySpace(space)).thenReturn(null);
    mockMvc.perform(get(REST_PATH).with(simpleUser()).param("spaceId", "1")).andExpect(status().isNotFound());

    when(matrixService.getRoomBySpace(space)).thenReturn(room);
    when(spaceService.isMember(space, SIMPLE_USER)).thenReturn(false);
    when(spaceService.isManager(space, SIMPLE_USER)).thenReturn(true);
    mockMvc.perform(get(REST_PATH).with(simpleUser()).param("spaceId", "1")).andExpect(status().isOk());
    when(spaceService.isManager(space, SIMPLE_USER)).thenReturn(false);
    when(spaceService.isSuperManager(SIMPLE_USER)).thenReturn(true);
    mockMvc.perform(get(REST_PATH).with(simpleUser()).param("spaceId", "1")).andExpect(status().isOk());
  }

  @Test
  void linkSpaceToRoom() throws Exception {
    ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isBadRequest());
    response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                            .param("spaceGroupId", "groupOne")
                                                            .param("roomId", "!roomIdenitifier:matrix.meeds.tn")
                                                            .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isNotFound());
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);
    Room linkedRoom = new Room();
    linkedRoom.setRoomId("!roomIdenitifier:matrix.meeds.tn");
    when(matrixService.linkSpaceToMatrixRoom(space, "!roomIdenitifier:matrix.meeds.tn")).thenReturn(linkedRoom);
    response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                            .param("spaceGroupId", "groupOne")
                                                            .param("roomId", "!roomIdenitifier:matrix.meeds.tn")
                                                            .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk()).andExpect(content().string("true"));
    verify(matrixService).linkSpaceToMatrixRoom(space, "!roomIdenitifier:matrix.meeds.tn");
  }

  @Test
  void linkSpaceToRoomRefusesAUserWhoCannotManageTheSpace() throws Exception {
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(false);
    Room roomOfTheSpace = new Room();
    roomOfTheSpace.setRoomId("!roomOfTheSpace:matrix.meeds.tn");
    when(matrixService.getRoomBySpace(space, true)).thenReturn(roomOfTheSpace);

    ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                          .param("spaceGroupId", "groupOne")
                                                                          .param("roomId", "!roomIdenitifier:matrix.meeds.tn")
                                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isForbidden());
    response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                            .param("spaceGroupId", "groupOne")
                                                            .param("roomId", "")
                                                            .param("create", "true")
                                                            .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isForbidden());

    verify(spaceService, times(2)).canManageSpace(space, SIMPLE_USER);
    verify(matrixService, never()).linkSpaceToMatrixRoom(any(Space.class), nullable(String.class));
    verify(matrixService, never()).createRoomForSpaceOnMatrix(any(Space.class));
    verify(matrixService, never()).isRoomIdInUse(nullable(String.class));
    verify(matrixService, never()).getRoomBySpace(any(Space.class), anyBoolean());
  }

  @Test
  void linkSpaceToRoomRefusesARoomThatIsNotOnTheServerOfThePlatform() throws Exception {
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);

    List<String> refusedRoomIds = Arrays.asList("!roomIdenitifier:other.server",
                                                "!roomIdenitifier:evil.example:matrix.meeds.tn",
                                                "!roomIdenitifier:evilmatrix.meeds.tn",
                                                "!roomIdenitifier:matrix.meeds.tn/../../deactivate/someone",
                                                "!roomIdenitifier/../x:matrix.meeds.tn",
                                                "roomIdenitifier:matrix.meeds.tn",
                                                "!roomIdenitifier:matrix.meeds.tn\n",
                                                "!:matrix.meeds.tn",
                                                // a room version 12 id carries no server part
                                                "!-GWecwzq27coEHKwQSgJnr2PzFDU_Pm6opoUwNkL_s8");
    for (String refusedRoomId : refusedRoomIds) {
      ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                            .param("spaceGroupId", "groupOne")
                                                                            .param("roomId", refusedRoomId)
                                                                            .contentType(MediaType.APPLICATION_JSON));
      response.andExpect(status().isBadRequest());
    }
    // a blank room id is refused too, unless the platform is asked to create it
    ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                          .param("spaceGroupId", "groupOne")
                                                                          .param("roomId", "")
                                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isBadRequest());

    verify(matrixService, never()).linkSpaceToMatrixRoom(any(Space.class), nullable(String.class));
    verify(matrixService, never()).createRoomForSpaceOnMatrix(any(Space.class));
  }

  @Test
  void linkSpaceToRoomRefusesARoomInUseByASpaceOrADirectMessage() throws Exception {
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);
    when(matrixService.isRoomIdInUse("!roomIdenitifier:matrix.meeds.tn")).thenReturn(true);
    when(matrixService.isRoomIdInUse("!roomIdenitifier")).thenReturn(true);

    ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                          .param("spaceGroupId", "groupOne")
                                                                          .param("roomId", "!roomIdenitifier:matrix.meeds.tn")
                                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isConflict());
    response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                            .param("spaceGroupId", "groupOne")
                                                            .param("roomId", "!roomIdenitifier")
                                                            .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isConflict());

    verify(matrixService, never()).linkSpaceToMatrixRoom(any(Space.class), nullable(String.class));
    verify(matrixService, never()).createRoomForSpaceOnMatrix(any(Space.class));
  }

  @Test
  void linkSpaceToRoomRefusesASpaceThatAlreadyHasARoomWhateverItsStatusOrId() throws Exception {
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);

    Room enabledRoom = new Room();
    enabledRoom.setRoomId("!enabledRoom:matrix.meeds.tn");
    enabledRoom.setStatus(RoomStatus.ENABLED.name());
    Room disabledRoom = new Room();
    disabledRoom.setRoomId("!disabledRoom:matrix.meeds.tn");
    disabledRoom.setStatus(RoomStatus.DISABLED.name());
    Room disabledRoomWithoutId = new Room();
    disabledRoomWithoutId.setStatus(RoomStatus.DISABLED.name());
    Room roomBeingEnabled = new Room();
    roomBeingEnabled.setStatus(RoomStatus.ENABLE_IN_PROGRESS.name());
    for (Room existingRoom : Arrays.asList(enabledRoom, disabledRoom, disabledRoomWithoutId, roomBeingEnabled)) {
      when(matrixService.getRoomBySpace(space, true)).thenReturn(existingRoom);

      ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                            .param("spaceGroupId", "groupOne")
                                                                            .param("roomId", "!roomIdenitifier:matrix.meeds.tn")
                                                                            .contentType(MediaType.APPLICATION_JSON));
      response.andExpect(status().isConflict());
      response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                              .param("spaceGroupId", "groupOne")
                                                              .param("roomId", "")
                                                              .param("create", "true")
                                                              .contentType(MediaType.APPLICATION_JSON));
      response.andExpect(status().isConflict());
    }

    verify(matrixService, never()).linkSpaceToMatrixRoom(any(Space.class), nullable(String.class));
    verify(matrixService, never()).createRoomForSpaceOnMatrix(any(Space.class));
  }

  @Test
  void linkSpaceToRoomAcceptsALegacyRoomIdStoredWithoutItsServerPart() throws Exception {
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);
    when(matrixService.linkSpaceToMatrixRoom(space, "!roomIdenitifier")).thenReturn(new Room());

    ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                          .param("spaceGroupId", "groupOne")
                                                                          .param("roomId", "!roomIdenitifier")
                                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
    verify(matrixService).linkSpaceToMatrixRoom(space, "!roomIdenitifier");
  }

  @Test
  void linkSpaceToRoomCreatesTheRoomForAManager() throws Exception {
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);
    when(matrixService.createRoomForSpaceOnMatrix(space)).thenReturn("!createdRoom");
    when(matrixService.linkSpaceToMatrixRoom(space, "!createdRoom")).thenReturn(new Room());

    ResultActions response = mockMvc.perform(post(REST_PATH + "/linkRoom").with(simpleUser())
                                                                          .param("spaceGroupId", "groupOne")
                                                                          .param("roomId", "")
                                                                          .param("create", "true")
                                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
    verify(matrixService).linkSpaceToMatrixRoom(space, "!createdRoom");
  }

  @Test
  void linkSpaceToRoomIsNotServedToAGetRequest() throws Exception {
    Space space = linkableSpace();
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);

    ResultActions response = mockMvc.perform(get(REST_PATH + "/linkRoom").with(simpleUser())
                                                                         .param("spaceGroupId", "groupOne")
                                                                         .param("roomId", "!roomIdenitifier:matrix.meeds.tn")
                                                                         .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isMethodNotAllowed());
    verify(matrixService, never()).linkSpaceToMatrixRoom(any(Space.class), nullable(String.class));
  }

  private Space linkableSpace() {
    Space space = new Space();
    space.setAvatarUrl("/avatar/of/the/space");
    space.setDisplayName("Test space");
    when(spaceService.getSpaceByGroupId("/spaces/groupOne")).thenReturn(space);
    return space;
  }

  @Test
  void getByRoomId() throws Exception {
    ResultActions response = mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser())
                                                                         .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isBadRequest());

    response = mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser())
                                                           .param("roomId", "!roomIdentifier")
                                                           .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isNotFound());

    Room room = new Room();
    room.setRoomId("!testRoom:matrix.meeds.tn");
    room.setSpaceId(1L);
    when(matrixService.getById("!testRoom:matrix.meeds.tn")).thenReturn(room);
    when(matrixService.canAccess(room, SIMPLE_USER)).thenReturn(true);
    response = mockMvc.perform(get(REST_PATH + "/byRoomId").with(simpleUser())
                                                           .param("roomId", "!testRoom:matrix.meeds.tn")
                                                           .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
  }

  /**
   * A room version 12 id whose hash contains the server name is looked up whole.
   * The id below was returned by createRoom on matrixdotorg/synapse:v1.165.0 and
   * ends with "s8".
   */
  @Test
  void getByRoomLooksUpARoomVersion12IdWhole() throws Exception {
    String roomV12Id = "!-GWecwzq27coEHKwQSgJnr2PzFDU_Pm6opoUwNkL_s8";
    PropertyManager.setProperty(MATRIX_SERVER_NAME, "s8");

    mockMvc.perform(get(REST_PATH + "/byRoom").with(simpleUser()).param("roomId", roomV12Id))
           .andExpect(status().isNotFound());

    verify(matrixService).getById(roomV12Id);
  }

  @Test
  void getByRoom() throws Exception {
    ResultActions response =
                           mockMvc.perform(get(REST_PATH + "/byRoom").with(simpleUser()).contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isBadRequest());

    response = mockMvc.perform(get(REST_PATH + "/byRoom").with(simpleUser())
                                                         .param("roomId", "!roomIdentifier:matrix.exo.tn")
                                                         .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isNotFound());
    response.andExpect(status().reason("There is no room with this ID"));

    Room room = new Room();
    room.setRoomId("!testRoom:matrix.meeds.tn");
    room.setSpaceId(1L);
    when(matrixService.getById("!testRoom")).thenReturn(room);
    when(matrixService.canAccess(room, SIMPLE_USER)).thenReturn(true);
    response = mockMvc.perform(get(REST_PATH + "/byRoom").with(simpleUser())
                                                         .param("roomId", "!testRoom:matrix.meeds.tn")
                                                         .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isNotFound());

    Space space1 = new Space();
    space1.setId(1);
    space1.setDisplayName("Space of Heroes");
    space1.setAvatarUrl("/Url/Of/Avatar.png");
    space1.setMembers(new String[] { "user1", "user2" });
    when(spaceService.getSpaceById(1)).thenReturn(space1);
    Identity spaceIdentity = new Identity("spaceOne", SpaceIdentityProvider.NAME);
    when(identityManager.getOrCreateSpaceIdentity(space1.getPrettyName())).thenReturn(spaceIdentity);

    response = mockMvc.perform(get(REST_PATH + "/byRoom").with(simpleUser())
                                                         .param("roomId", "!testRoom:matrix.meeds.tn")
                                                         .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

    room.setSpaceId(null);
    room.setFirstParticipant(SIMPLE_USER);
    room.setSecondParticipant(ADMIN_USER);

    Identity userIdentity = new Identity(OrganizationIdentityProvider.NAME, ADMIN_USER);
    when(identityManager.getOrCreateUserIdentity(ADMIN_USER)).thenReturn(userIdentity);

    response = mockMvc.perform(get(REST_PATH + "/byRoom").with(simpleUser())
                                                         .param("roomId", "!testRoom:matrix.meeds.tn")
                                                         .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

    // 404 for a room the user cannot access
    when(matrixService.canAccess(room, SIMPLE_USER)).thenReturn(false);
    mockMvc.perform(get(REST_PATH + "/byRoom").with(simpleUser()).param("roomId", "!testRoom:matrix.meeds.tn"))
           .andExpect(status().isNotFound())
           .andExpect(status().reason("There is no room with this ID"));
  }

  @Test
  void getUserDirectMessagingRooms() throws Exception {
    ResultActions response = mockMvc.perform(get(REST_PATH + "/dmRooms").with(simpleUser())
                                                                        .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isBadRequest());

    mockMvc.perform(get(REST_PATH + "/dmRooms").with(simpleUser()).param("user", "john"))
           .andExpect(status().isForbidden())
           .andExpect(status().reason("Only the user can list their direct messaging rooms"));
    verify(matrixService, never()).getMatrixDMRoomsOfUser(anyString());

    response = mockMvc.perform(get(REST_PATH + "/dmRooms").with(simpleUser())
                                                          .param("user", SIMPLE_USER)
                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
    response.andExpect(content().string("{}"))
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

    Room room = new Room();
    room.setRoomId("!ThisIsARoom:matrix.meeds.tn");
    room.setSpaceId(null);
    room.setFirstParticipant("userOne");
    room.setSecondParticipant(SIMPLE_USER);
    when(matrixService.getMatrixDMRoomsOfUser(SIMPLE_USER)).thenReturn(Collections.singletonList(room));

    Identity userIdentity = new Identity();
    userIdentity.setRemoteId("userOne");
    userIdentity.setId("1");
    Profile profile = new Profile(userIdentity);
    profile.getProperties().put(USER_MATRIX_ID, "userOne");
    userIdentity.setProfile(profile);
    when(identityManager.getOrCreateUserIdentity("userOne")).thenReturn(userIdentity);

    response = mockMvc.perform(get(REST_PATH + "/dmRooms").with(simpleUser())
                                                          .param("user", SIMPLE_USER)
                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
    response.andExpect(content().string("{\"@userOne:matrix.meeds.tn\":[\"!ThisIsARoom:matrix.meeds.tn\"]}"));
  }

  @SneakyThrows
  public static final <T> T fromJsonString(String value, Class<T> resultClass) {
    if (StringUtils.isBlank(value)) {
      return null;
    }
    return OBJECT_MAPPER.readValue(value, resultClass);
  }

  @Test
  void enableChat() throws Exception {
    ResultActions response = mockMvc.perform(put(REST_PATH + "/enable/1").with(simpleUser())
                                                                         .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isForbidden());

    Space space1 = new Space();
    space1.setId(1);
    space1.setDisplayName("Space of Heroes");
    space1.setAvatarUrl("/Url/Of/Avatar.png");
    space1.setMembers(new String[] { "user1", "user2" });
    Room room = new Room();
    room.setRoomId("!testRoom:matrix.meeds.tn");
    room.setSpaceId(1L);
    when(matrixService.enableSpaceChat(space1, true)).thenReturn(room);
    when(matrixService.getRoomBySpace(space1, true)).thenReturn(room);

    when(spaceService.getSpaceById("1")).thenReturn(space1);
    when(spaceService.canManageSpace(space1, SIMPLE_USER)).thenReturn(true);

    response = mockMvc.perform(put(REST_PATH + "/enable/1").with(simpleUser()).contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
  }

  @Test
  void disableChat() throws Exception {
    ResultActions response = mockMvc.perform(put(REST_PATH + "/disable/1").with(simpleUser())
                                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isForbidden());

    Space space1 = new Space();
    space1.setId(1);
    space1.setDisplayName("Space of Heroes");
    space1.setAvatarUrl("/Url/Of/Avatar.png");
    space1.setMembers(new String[] { "user1", "user2" });
    Room room = new Room();
    room.setRoomId("!testRoom:matrix.meeds.tn");
    room.setSpaceId(1L);
    when(matrixService.enableSpaceChat(space1, false)).thenReturn(room);
    when(matrixService.getRoomBySpace(space1, true)).thenReturn(room);

    when(spaceService.getSpaceById("1")).thenReturn(space1);
    when(spaceService.canManageSpace(space1, SIMPLE_USER)).thenReturn(true);

    response = mockMvc.perform(put(REST_PATH + "/disable/1").with(simpleUser()).contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
  }

  @Test
  void muteRoom() throws Exception {
    String roomId = "!testRoomToMute:matrix.meeds.tn";
    doNothing().when(chatNotificationService).toggleMutePrivateRoom(SIMPLE_USER, roomId);

    ResultActions response = mockMvc.perform(post(REST_PATH + "/muteRoom").with(simpleUser())
                                                                          .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                                                                          .param("roomId", roomId));

    response.andExpect(status().isOk());
    response.andExpect(content().string("Room muted successfully"));

    verify(chatNotificationService, times(1)).toggleMutePrivateRoom(SIMPLE_USER, roomId);
  }

  @Test
  void testNotify() throws Exception {
    PropertyManager.setProperty(MATRIX_JWT_SECRET, "InsufficientToken");
    String jsonNotification =
                            """
                                {
                                  "notification": {
                                    "content": {
                                      "body": "I'm floating in a most peculiar way.",
                                      "msgtype": "m.text"
                                    },
                                    "counts": {
                                      "missed_calls": 1,
                                      "unread": 2
                                    },
                                    "devices": [
                                      {
                                        "app_id": "org.matrix.matrixConsole.ios",
                                        "data": {},
                                        "pushkey": "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJ1c2VyIiwibmFtZSI6IkpvaG4gRG9lIiwiYWRtaW4iOnRydWUsImlhdCI6MTUxNjIzOTAyMn0._yNyipMgOp5G2giBZPrne1jcCHeyEiKda_kQOW_bvZM",
                                        "pushkey_ts": 12345678,
                                        "tweaks": {
                                          "sound": "bing"
                                        }
                                      }
                                    ],
                                    "event_id": "$3957tyerfgewrf384",
                                    "prio": "high",
                                    "room_alias": "#exampleroom:matrix.org",
                                    "room_id": "!slw48wfj34rtnrf:example.com",
                                    "room_name": "Mission Control",
                                    "sender": "@exampleuser:matrix.org",
                                    "sender_display_name": "Major Tom",
                                    "type": "m.room.message"
                                  }
                                }
                                """;
    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(jsonNotification)
                                                                        .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isInternalServerError());

    PropertyManager.setProperty(MATRIX_JWT_SECRET, "ThisIsASampleJWTTokenFoeTestingPurposes");
    when(matrixService.getUserFullMatrixID(SIMPLE_USER)).thenReturn("@user:matrix.meeds.tn");
    when(matrixService.findUserByMatrixId("@user:matrix.meeds.tn")).thenReturn(SIMPLE_USER);

    when(identityManager.identityExisted(OrganizationIdentityProvider.NAME, "user")).thenReturn(true);
    response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                          .content(jsonNotification)
                                                          .contentType(MediaType.APPLICATION_JSON));
    response.andExpect(status().isOk());
    response.andExpect(content().string("""
        {
          "rejected": []
        }
        """));
  }

  /**
   * A pushkey signed with another secret (the secret was changed after the
   * pusher was registered) is rejected, as an expired one is, so that Synapse
   * removes the pusher: answering an HTTP error makes it retry the same push,
   * and hold the pusher's later pushes, for up to 24 h.
   */
  @Test
  void notifyRejectsAPushKeyThatDoesNotVerifyWithTheCurrentSecret() throws Exception {
    PropertyManager.setProperty(MATRIX_JWT_SECRET, "AnotherSecretThanTheOneThatSignedThePushKey");
    String pushKey =
                   "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiJ1c2VyIiwibmFtZSI6IkpvaG4gRG9lIiwiYWRtaW4iOnRydWUsImlhdCI6MTUxNjIzOTAyMn0._yNyipMgOp5G2giBZPrne1jcCHeyEiKda_kQOW_bvZM";
    String jsonNotification = """
        {"notification": {"devices": [{"app_id": "org.matrix.matrixConsole.ios", "pushkey": "%s"}],
          "event_id": "$3957tyerfgewrf384", "room_id": "!slw48wfj34rtnrf:example.com", "type": "m.room.message"}}
        """.formatted(pushKey);

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(jsonNotification)
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[\"" + pushKey + "\"]}", true));
    verify(chatNotificationService, never()).onMatrixPushReceived(any(), any(), any(), any());
  }

  /**
   * An expired pushkey is rejected, with the same answer.
   */
  @Test
  void notifyRejectsAnExpiredPushKey() throws Exception {
    String secret = "ThisIsASampleJWTTokenFoeTestingPurposes";
    PropertyManager.setProperty(MATRIX_JWT_SECRET, secret);
    String pushKey = Jwts.builder()
                         .setSubject("user")
                         .setExpiration(new Date(System.currentTimeMillis() - 60_000L))
                         .signWith(Keys.hmacShaKeyFor(secret.getBytes()))
                         .compact();
    String jsonNotification = """
        {"notification": {"devices": [{"app_id": "org.matrix.matrixConsole.ios", "pushkey": "%s"}],
          "event_id": "$3957tyerfgewrf384", "room_id": "!slw48wfj34rtnrf:example.com", "type": "m.room.message"}}
        """.formatted(pushKey);

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(jsonNotification)
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[\"" + pushKey + "\"]}", true));
    verify(chatNotificationService, never()).onMatrixPushReceived(any(), any(), any(), any());
  }

  /**
   * A pushkey signed under a longer secret (jjwt picks HS512 from 64 bytes)
   * that the current, shorter but valid secret cannot verify is rejected too,
   * not answered with the HTTP error of a secret that is too weak.
   */
  @Test
  void notifyRejectsAPushKeySignedUnderALongerPreviousSecret() throws Exception {
    String previousSecret = "P".repeat(64);
    PropertyManager.setProperty(MATRIX_JWT_SECRET, "ThisIsASampleJWTTokenFoeTestingPurposes");
    String pushKey = Jwts.builder()
                         .setSubject("user")
                         .setExpiration(new Date(System.currentTimeMillis() + 60_000L))
                         .signWith(Keys.hmacShaKeyFor(previousSecret.getBytes()))
                         .compact();

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(pushOf(pushKey))
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[\"" + pushKey + "\"]}", true));
    verify(chatNotificationService, never()).onMatrixPushReceived(any(), any(), any(), any());
  }

  /**
   * A secret that is blank is a server problem, not the push key's: it is
   * answered with the HTTP error, never with a rejection that would
   * unregister every pusher.
   */
  @Test
  void notifyStaysAnErrorWhenTheSecretIsBlank() throws Exception {
    String secret = "ThisIsASampleJWTTokenFoeTestingPurposes";
    String pushKey = Jwts.builder()
                         .setSubject("user")
                         .setExpiration(new Date(System.currentTimeMillis() + 60_000L))
                         .signWith(Keys.hmacShaKeyFor(secret.getBytes()))
                         .compact();
    PropertyManager.setProperty(MATRIX_JWT_SECRET, " ");

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(pushOf(pushKey))
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isInternalServerError());
    verify(chatNotificationService, never()).onMatrixPushReceived(any(), any(), any(), any());
  }

  /**
   * A valid push key of an account that does not exist (anymore) is answered
   * 2xx with nothing rejected, and the push is not handled.
   */
  @Test
  void notifyAnswersOkToAValidPushKeyOfAnUnknownAccount() throws Exception {
    String secret = "ThisIsASampleJWTTokenFoeTestingPurposes";
    PropertyManager.setProperty(MATRIX_JWT_SECRET, secret);
    when(matrixService.getUserFullMatrixID(SIMPLE_USER)).thenReturn("@user:matrix.meeds.tn");
    when(matrixService.findUserByMatrixId("@user:matrix.meeds.tn")).thenReturn(SIMPLE_USER);
    when(identityManager.identityExisted(OrganizationIdentityProvider.NAME, "user")).thenReturn(false);
    String pushKey = Jwts.builder()
                         .setSubject("user")
                         .setExpiration(new Date(System.currentTimeMillis() + 60_000L))
                         .signWith(Keys.hmacShaKeyFor(secret.getBytes()))
                         .compact();

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(pushOf(pushKey))
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[]}", true));
    verify(chatNotificationService, never()).onMatrixPushReceived(any(), any(), any(), any());
  }

  /**
   * The answer is JSON whatever the caller accepts: a pushkey the caller sent is
   * echoed in it, and a text or HTML answer would reflect it.
   */
  @Test
  void notifyAnswersJsonOnly() throws Exception {
    PropertyManager.setProperty(MATRIX_JWT_SECRET, "ThisIsASampleJWTTokenFoeTestingPurposes");

    mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                               .accept(MediaType.TEXT_HTML)
                                               .content(pushOf("<b>not-a-jwt</b>"))
                                               .contentType(MediaType.APPLICATION_JSON))
           .andExpect(status().isOk())
           .andExpect(content().contentType(MediaType.APPLICATION_JSON));

    mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                               .accept(MediaType.ALL)
                                               .content(pushOf("not-a-jwt"))
                                               .contentType(MediaType.APPLICATION_JSON))
           .andExpect(status().isOk())
           .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON));
  }

  /**
   * A push that carries no device, or a device without a pushkey, has nothing
   * to deliver and nothing to retry: it is answered 2xx, as any push the
   * gateway ignores.
   */
  @Test
  void notifyAnswersOkToAPushWithoutDeviceOrPushKey() throws Exception {
    PropertyManager.setProperty(MATRIX_JWT_SECRET, "ThisIsASampleJWTTokenFoeTestingPurposes");
    for (String body : List.of("{\"notification\": {\"event_id\": \"$e\", \"room_id\": \"!r:b\"}}",
                               "{\"notification\": {\"devices\": [], \"event_id\": \"$e\", \"room_id\": \"!r:b\"}}",
                               "{\"notification\": {\"devices\": [{\"app_id\": \"org.matrix.matrixConsole.ios\"}], \"event_id\": \"$e\"}}",
                               "{}",
                               " ")) {
      ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                          .content(body)
                                                                          .contentType(MediaType.APPLICATION_JSON));
      response.andExpect(status().isOk());
      response.andExpect(content().json("{\"rejected\":[]}", true));
    }
    verify(chatNotificationService, never()).onMatrixPushReceived(any(), any(), any(), any());
  }

  /**
   * A push whose event cannot be handled is answered 2xx: Synapse holds every
   * later push of the pusher behind an event it is answered an error for.
   */
  @Test
  void notifyAnswersOkWhenTheEventOfAPushCannotBeHandled() throws Exception {
    String secret = "ThisIsASampleJWTTokenFoeTestingPurposes";
    PropertyManager.setProperty(MATRIX_JWT_SECRET, secret);
    when(matrixService.getUserFullMatrixID(SIMPLE_USER)).thenReturn("@user:matrix.meeds.tn");
    when(matrixService.findUserByMatrixId("@user:matrix.meeds.tn")).thenReturn(SIMPLE_USER);
    when(identityManager.identityExisted(OrganizationIdentityProvider.NAME, "user")).thenReturn(true);
    String pushKey = Jwts.builder()
                         .setSubject("user")
                         .setExpiration(new Date(System.currentTimeMillis() + 60_000L))
                         .signWith(Keys.hmacShaKeyFor(secret.getBytes()))
                         .compact();
    doThrow(new IllegalStateException("the event cannot be read")).when(chatNotificationService)
                                                                  .onMatrixPushReceived("$3957tyerfgewrf384",
                                                                                        "!slw48wfj34rtnrf:example.com",
                                                                                        "user",
                                                                                        pushKey);

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(pushOf(pushKey))
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[]}", true));
    verify(chatNotificationService).onMatrixPushReceived("$3957tyerfgewrf384", "!slw48wfj34rtnrf:example.com", "user", pushKey);
  }

  private static String pushOf(String pushKey) {
    return """
        {"notification": {"devices": [{"app_id": "org.matrix.matrixConsole.ios", "pushkey": "%s"}],
          "event_id": "$3957tyerfgewrf384", "room_id": "!slw48wfj34rtnrf:example.com", "type": "m.room.message"}}
        """.formatted(pushKey);
  }

  /**
   * A pushkey that is not a JWT at all is rejected the same way.
   */
  @Test
  void notifyRejectsAPushKeyThatIsNotAJwt() throws Exception {
    PropertyManager.setProperty(MATRIX_JWT_SECRET, "ThisIsASampleJWTTokenFoeTestingPurposes");
    String jsonNotification = """
        {"notification": {"devices": [{"app_id": "org.matrix.matrixConsole.ios", "pushkey": "not-a-jwt"}],
          "event_id": "$3957tyerfgewrf384", "room_id": "!slw48wfj34rtnrf:example.com", "type": "m.room.message"}}
        """;

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").with(simpleUser())
                                                                        .content(jsonNotification)
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[\"not-a-jwt\"]}", true));
    verify(chatNotificationService, never()).onMatrixPushReceived(any(), any(), any(), any());
  }

  @Test
  void getMatrixId() throws Exception {
    ResultActions response = mockMvc.perform(get(REST_PATH + "/findId/demo").with(simpleUser())
                                                                            .contentType(MediaType.APPLICATION_FORM_URLENCODED));

    response.andExpect(status().isNotFound());

    when(matrixService.getMatrixIdForUser("demo")).thenReturn("@demo:matrix.exo.tn");
    response = mockMvc.perform(get(REST_PATH + "/findId/demo").with(simpleUser())
                                                              .contentType(MediaType.APPLICATION_FORM_URLENCODED));

    response.andExpect(status().isOk());
    response.andExpect(content().string("@demo:matrix.exo.tn"));
  }

  @Test
  void getChatAuthorizationStatus() throws Exception {
    ResultActions response = mockMvc.perform(get(REST_PATH
        + "/spaceChatSetting/0").with(simpleUser()).contentType(MediaType.APPLICATION_FORM_URLENCODED));

    response.andExpect(status().isBadRequest());

    // no space of that number
    when(spaceService.getSpaceById(1)).thenReturn(null);
    when(spaceService.canViewSpace(null, SIMPLE_USER)).thenReturn(true);
    response = mockMvc.perform(get(REST_PATH + "/spaceChatSetting/1").with(simpleUser())
                                                                     .contentType(MediaType.APPLICATION_FORM_URLENCODED));

    response.andExpect(status().isForbidden())
            .andExpect(status().reason("Not allowed to access the chat of this space"));

    Space space = new Space();
    space.setId(1);
    space.setTemplateId(1);
    space.setDisplayName("Test space");
    when(spaceService.getSpaceById(1)).thenReturn(space);
    Room spaceRoom = new Room();
    spaceRoom.setId(1);
    spaceRoom.setSpaceId(1L);
    spaceRoom.setStatus(RoomStatus.ENABLED.name());

    // a user who cannot access the space
    mockMvc.perform(get(REST_PATH + "/spaceChatSetting/1").with(simpleUser()))
           .andExpect(status().isForbidden())
           .andExpect(status().reason("Not allowed to access the chat of this space"));
    verify(matrixService, never()).getRoomBySpace(space);
    when(spaceService.canViewSpace(space, SIMPLE_USER)).thenReturn(true);

    SpaceTemplateSetting spaceTemplateSetting = new SpaceTemplateSetting(1, "Template One", "/icon.png", true, true);
    ChatSettingsEntity chatSettings = new ChatSettingsEntity(true, true, true, List.of(spaceTemplateSetting));
    when(matrixService.loadChatSettings(anyString(), any())).thenReturn(chatSettings);
    when(matrixService.isChatAuthorizedByAdministration(space)).thenReturn(true);
    when(matrixService.getRoomBySpace(space)).thenReturn(spaceRoom);
    response = mockMvc.perform(get(REST_PATH + "/spaceChatSetting/1").with(simpleUser())
                                                                     .contentType(MediaType.APPLICATION_FORM_URLENCODED));

    response.andExpect(status().isOk())
            .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    response.andExpect(content().string("""
        {
          "chatAuthorizedForSpace": true
        }
        """));
  }

  /**
   * A user who can access the space gets its chat room, or 404 when the space
   * has none, and a manager also gets a disabled one. Any other request is
   * refused.
   */
  @Test
  void getSpaceRoom() throws Exception {
    Space space = new Space();
    space.setId(1);
    space.setDisplayName("Test space");
    space.setMembers(new String[0]);
    when(spaceService.getSpaceById(1L)).thenReturn(space);
    Room room = new Room();
    room.setRoomId("!spaceRoom:matrix.meeds.tn");
    room.setSpaceId(1L);
    room.setStatus(RoomStatus.ENABLED.name());
    when(matrixService.getById("!spaceRoom:matrix.meeds.tn", true)).thenReturn(room);

    // no space of that number
    when(spaceService.canViewSpace(null, SIMPLE_USER)).thenReturn(true);
    mockMvc.perform(get(REST_PATH + "/spaceRoom").with(simpleUser()).param("spaceId", "9"))
           .andExpect(status().isForbidden())
           .andExpect(status().reason("Not allowed to access the chat of this space"));

    // a space the user cannot open
    mockMvc.perform(get(REST_PATH + "/spaceRoom").with(simpleUser()).param("spaceId", "1"))
           .andExpect(status().isForbidden())
           .andExpect(status().reason("Not allowed to access the chat of this space"));
    when(matrixService.getRoomBySpace(space)).thenReturn(room);
    mockMvc.perform(get(REST_PATH + "/spaceRoom").with(simpleUser()).param("spaceId", "1")).andExpect(status().isForbidden());
    verify(matrixService, never()).getRoomBySpace(space);
    verify(matrixService, never()).getRoomBySpace(space, true);

    when(spaceService.canViewSpace(space, SIMPLE_USER)).thenReturn(true);
    mockMvc.perform(get(REST_PATH + "/spaceRoom").with(simpleUser()).param("spaceId", "1"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.id").value("!spaceRoom:matrix.meeds.tn"))
           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    when(matrixService.getRoomBySpace(space)).thenReturn(null);
    mockMvc.perform(get(REST_PATH + "/spaceRoom").with(simpleUser()).param("spaceId", "1")).andExpect(status().isNotFound());

    room.setStatus(RoomStatus.DISABLED.name());
    when(spaceService.canManageSpace(space, SIMPLE_USER)).thenReturn(true);
    when(matrixService.getRoomBySpace(space, true)).thenReturn(room);
    mockMvc.perform(get(REST_PATH + "/spaceRoom").with(simpleUser()).param("spaceId", "1"))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.status").value(RoomStatus.DISABLED.name()));
  }

  /**
   * No cache keeps an answer of these addresses, a refusal included.
   */
  @Test
  void theRefusalsOfTheRoomAddressesAreNotCached() throws Exception {
    for (String address : List.of("?spaceId=9",
                                  "/dmRoom?firstParticipant=userOne&secondParticipant=userTwo",
                                  "/dmRooms?user=john",
                                  "/byRoom?roomId=!noRoom:matrix.meeds.tn",
                                  "/byRoomId?roomId=!noRoom:matrix.meeds.tn",
                                  "/spaceRoom?spaceId=9",
                                  "/spaceChatSetting/9")) {
      mockMvc.perform(get(REST_PATH + address).with(simpleUser()))
             .andExpect(status().is(address.startsWith("/byRoom") ? 404 : 403))
             .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));
    }
  }

  @Test
  void markRoomAsRead() throws Exception {
    mockMvc.perform(post(REST_PATH + "/rooms/!room:matrix.meeds.tn/read").with(simpleUser())
                                                                          .param("eventId", "$evt")
                                                                          .param("ts", "5000"))
           .andExpect(status().isNoContent());
    verify(chatNotificationService).markRoomAsRead("user", "!room:matrix.meeds.tn", "$evt", 5000L);

    doThrow(new IllegalAccessException("Not a member of this room")).when(chatNotificationService)
                                                                   .markRoomAsRead("user",
                                                                                   "!other:matrix.meeds.tn",
                                                                                   "$evt",
                                                                                   null);
    mockMvc.perform(post(REST_PATH + "/rooms/!other:matrix.meeds.tn/read").with(simpleUser()).param("eventId", "$evt"))
           .andExpect(status().isForbidden())
           .andExpect(status().reason("Not a member of this room"));

    mockMvc.perform(post(REST_PATH + "/rooms/!room:matrix.meeds.tn/read").param("eventId", "$evt"))
           .andExpect(status().isForbidden());

    doThrow(new IllegalArgumentException("matrix.markRoomAsRead.invalidParameters")).when(chatNotificationService)
                                                                                  .markRoomAsRead("user", "!room:matrix.meeds.tn", "bad", null);
    mockMvc.perform(post(REST_PATH + "/rooms/!room:matrix.meeds.tn/read").with(simpleUser()).param("eventId", "bad"))
           .andExpect(status().isBadRequest());

    // the receipt could not be posted: nothing was marked read, the caller must know
    doThrow(new IllegalStateException("matrix.markRoomAsRead.receiptNotPosted")).when(chatNotificationService)
                                                                              .markRoomAsRead("user", "!room:matrix.meeds.tn", "$down", null);
    mockMvc.perform(post(REST_PATH + "/rooms/!room:matrix.meeds.tn/read").with(simpleUser()).param("eventId", "$down"))
           .andExpect(status().isInternalServerError());
  }

  @Test
  void workerPushIsHandedOverWhateverTheJwtSecret() throws Exception {
    when(agentPusherService.getPushableLogin(AGENT_PUSHKEY)).thenReturn("lea");

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").content(agentPush(AGENT_PUSHKEY))
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[]}", true));
    verify(chatNotificationService).onAgentPushReceived("$mention", "!room:matrix.meeds.tn", "lea");
    verify(chatNotificationService, never()).onMatrixPushReceived(anyString(), anyString(), anyString(), anyString());
  }

  /**
   * A key the pusher service does not accept, forged or naming an account
   * that lost its kind or its Matrix account, is answered as rejected; the
   * decision itself is pinned in {@code MatrixAgentPusherServiceTest}.
   */
  @Test
  void workerKeyThePusherServiceDoesNotAcceptIsRejected() throws Exception {
    when(agentPusherService.getPushableLogin(AGENT_PUSHKEY)).thenReturn(null);

    ResultActions response = mockMvc.perform(post(REST_PATH + "/notify").content(agentPush(AGENT_PUSHKEY))
                                                                        .contentType(MediaType.APPLICATION_JSON));

    response.andExpect(status().isOk());
    response.andExpect(content().json("{\"rejected\":[\"" + AGENT_PUSHKEY + "\"]}", true));
    verify(chatNotificationService, never()).onAgentPushReceived(anyString(), anyString(), anyString());
  }

  /**
   * A worker's push never gets an error answer, which would make Synapse
   * retry that event before every later one of the worker's.
   */
  @Test
  void workerPushFailureStillAnswersNothingRejected() throws Exception {
    when(agentPusherService.getPushableLogin(AGENT_PUSHKEY)).thenReturn("lea");
    org.mockito.Mockito.doThrow(new IllegalStateException("boom"))
                       .when(chatNotificationService)
                       .onAgentPushReceived(anyString(), anyString(), anyString());
    mockMvc.perform(post(REST_PATH + "/notify").content(agentPush(AGENT_PUSHKEY)).contentType(MediaType.APPLICATION_JSON))
           .andExpect(status().isOk())
           .andExpect(content().json("{\"rejected\":[]}", true));

    when(agentPusherService.getPushableLogin(AGENT_PUSHKEY)).thenThrow(new IllegalStateException("IDM down"));
    mockMvc.perform(post(REST_PATH + "/notify").content(agentPush(AGENT_PUSHKEY)).contentType(MediaType.APPLICATION_JSON))
           .andExpect(status().isOk())
           .andExpect(content().json("{\"rejected\":[]}", true));
  }

  @Test
  void notifyAnswersJson() throws Exception {
    setUpPushedUser();
    String pushKey = pushKey(60_000);

    for (String accept : ACCEPT_HEADERS) {
      assertNotifyAnswersJson(userPush(pushKey), accept, "{\"rejected\":[]}");
    }
    verify(chatNotificationService, times(ACCEPT_HEADERS.length)).onMatrixPushReceived("$mention",
                                                                                       "!room:matrix.meeds.tn",
                                                                                       SIMPLE_USER,
                                                                                       pushKey);
  }

  @Test
  void notifyAnswersJsonForAnExpiredKey() throws Exception {
    setUpPushedUser();
    String pushKey = pushKey(-60_000);

    for (String accept : ACCEPT_HEADERS) {
      assertNotifyAnswersJson(userPush(pushKey), accept, "{\"rejected\":[\"" + pushKey + "\"]}");
    }
    verify(chatNotificationService, never()).onMatrixPushReceived(nullable(String.class),
                                                                  nullable(String.class),
                                                                  nullable(String.class),
                                                                  nullable(String.class));
  }

  @Test
  void notifyAnswersJsonForAWorkerPush() throws Exception {
    when(agentPusherService.getPushableLogin(AGENT_PUSHKEY)).thenReturn("lea");
    for (String accept : ACCEPT_HEADERS) {
      assertNotifyAnswersJson(agentPush(AGENT_PUSHKEY), accept, "{\"rejected\":[]}");
    }

    when(agentPusherService.getPushableLogin(AGENT_PUSHKEY)).thenReturn(null);
    for (String accept : ACCEPT_HEADERS) {
      assertNotifyAnswersJson(agentPush(AGENT_PUSHKEY), accept, "{\"rejected\":[\"" + AGENT_PUSHKEY + "\"]}");
    }
  }

  private void setUpPushedUser() {
    PropertyManager.setProperty(MATRIX_JWT_SECRET, PUSH_SECRET);
    when(matrixService.getUserFullMatrixID(SIMPLE_USER)).thenReturn("@user:matrix.meeds.tn");
    when(matrixService.findUserByMatrixId("@user:matrix.meeds.tn")).thenReturn(SIMPLE_USER);
    when(identityManager.identityExisted(OrganizationIdentityProvider.NAME, SIMPLE_USER)).thenReturn(true);
  }

  private String pushKey(long expiresInMillis) {
    return Jwts.builder()
               .subject(SIMPLE_USER)
               .expiration(new Date(System.currentTimeMillis() + expiresInMillis))
               .signWith(Keys.hmacShaKeyFor(PUSH_SECRET.getBytes()))
               .compact();
  }

  private void assertNotifyAnswersJson(String push, String accept, String expectedAnswer) throws Exception {
    MockHttpServletRequestBuilder request = post(REST_PATH + "/notify").content(push).contentType(MediaType.APPLICATION_JSON);
    if (accept != null) {
      request.header("Accept", accept);
    }
    MockHttpServletResponse response = mockMvc.perform(request).andReturn().getResponse();
    String requestedWith = "Accept: " + accept;
    assertEquals(200, response.getStatus(), requestedWith);
    assertEquals(MediaType.APPLICATION_JSON_VALUE, response.getContentType(), requestedWith);
    JSONAssert.assertEquals(requestedWith, expectedAnswer, response.getContentAsString(), true);
  }

  private String userPush(String pushkey) {
    return """
        {"notification":{"event_id":"$mention","room_id":"!room:matrix.meeds.tn",
          "devices":[{"app_id":"exo.matrix.app","pushkey":"%s","pushkey_ts":12345678}]}}
        """.formatted(pushkey);
  }

  private String agentPush(String pushkey) {
    return """
        {"notification":{"event_id":"$mention","room_id":"!room:matrix.meeds.tn",
          "devices":[{"app_id":"exo.matrix.agent","pushkey":"%s","pushkey_ts":12345678}]}}
        """.formatted(pushkey);
  }
}
