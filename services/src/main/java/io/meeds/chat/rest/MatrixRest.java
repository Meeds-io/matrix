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

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jws;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import io.meeds.chat.entity.RoomStatus;
import io.meeds.chat.model.ChatSearchResult;
import io.meeds.chat.service.model.ChatSettingsEntity;
import io.meeds.chat.model.Room;
import io.meeds.chat.service.ChatNotificationService;
import io.meeds.chat.service.MatrixAgentPusherService;
import io.meeds.chat.service.MatrixSynchronizationService;
import io.meeds.chat.service.utils.AsyncTaskUtils;
import io.meeds.chat.service.utils.MatrixException;
import io.meeds.chat.service.utils.MatrixRoomIdUtils;
import io.meeds.chat.service.utils.MatrixUnauthorizedException;
import io.meeds.chat.service.model.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.parameters.RequestBody;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.apache.commons.lang3.StringUtils;
import io.meeds.chat.service.MatrixService;
import org.exoplatform.commons.ObjectAlreadyExistsException;
import org.exoplatform.commons.api.notification.model.UserSetting;
import org.exoplatform.commons.api.notification.service.setting.UserSettingService;
import org.exoplatform.commons.api.notification.service.storage.NotificationService;
import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.container.ExoContainerContext;
import org.exoplatform.container.PortalContainer;
import org.exoplatform.container.component.RequestLifeCycle;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.services.rest.resource.ResourceContainer;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.provider.OrganizationIdentityProvider;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.ws.frameworks.json.impl.JsonGeneratorImpl;
import org.exoplatform.ws.frameworks.json.value.JsonValue;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.*;
import javax.crypto.SecretKey;

import static io.meeds.chat.service.utils.MatrixConstants.*;

@RestController
@RequestMapping("/matrix")
@Tag(name = "/matrix", description = "Manages Matrix integration")
public class MatrixRest implements ResourceContainer {

  private static final Log             LOG = ExoLogger.getLogger(MatrixRest.class.toString());

  /** The push gateway answer when no pusher is rejected. */
  private static final String          NOTHING_REJECTED_ANSWER = "{ \"rejected\": [] }";

  /** The push gateway answer rejecting one pusher, whose key is a JSON string. */
  private static final String          REJECTED_ANSWER_FORMAT  = "{ \"rejected\": [%s] }";

  /** The answer to a user who cannot access the chat of a space. */
  private static final String          SPACE_ACCESS_REFUSED    = "Not allowed to access the chat of this space";

  private static final String          ROOM_NOT_RECORDED       = "The direct messaging room could not be recorded";

  @Autowired
  private SpaceService                 spaceService;

  @Autowired
  private MatrixService                matrixService;

  @Autowired
  private MatrixSynchronizationService matrixSynchronizationService;

  @Autowired
  private IdentityManager              identityManager;

  @Autowired
  private NotificationService          notificationService;

  @Autowired
  private ResourceBundleService        resourceBundleService;

  @Autowired
  private ChatNotificationService      chatNotificationService;

  @Autowired
  private MatrixAgentPusherService     agentPusherService;

  @GetMapping
  @Secured("users")
  @Operation(summary = "Get the matrix room bound to the current space", method = "GET", description = "Get the id of the matrix room bound to the current space")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Invalid query input"),
      @ApiResponse(responseCode = "403", description = "The user cannot access the space"),
      @ApiResponse(responseCode = "404", description = "The space has no chat room"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public RoomEntity getMatrixRoomBySpaceId(HttpServletRequest request,
                                           HttpServletResponse response,
                                           @Parameter(description = "The space Id")
                                           @RequestParam(name = "spaceId")
                                           String spaceId) {
    preventCaching(response);
    if (StringUtils.isBlank(spaceId)) {
      LOG.error("Could not get the URL for the space, missing space ID");
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the space Id parameter is required!");
    }
    Space space = this.spaceService.getSpaceById(spaceId);
    String userName = request.getRemoteUser();
    if (space == null || (!spaceService.isMember(space, userName) && !spaceService.isManager(space, userName)
        && !spaceService.isSuperManager(userName))) {
      LOG.debug("Refused to get the chat room of the space {}", spaceId);
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, SPACE_ACCESS_REFUSED);
    }

    Room room = matrixService.getRoomBySpace(space);

    if (room == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "no Matrix room for space " + space.getDisplayName());
    }
    return buildRoomEntityFromRoom(room, userName);
  }

  @GetMapping("dmRoom")
  @Secured("users")
  @Operation(summary = "Get the matrix room used for direct messaging between provided users", method = "GET", description = "Get the matrix room used for direct messaging between provided users")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Invalid query input"),
      @ApiResponse(responseCode = "403", description = "The caller is not one of the participants"),
      @ApiResponse(responseCode = "404", description = "The participants have no direct messaging room"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public RoomEntity getDirectMessagingRoom(HttpServletRequest request,
                                           HttpServletResponse response,
                                           @Parameter(description = "The first participant")
                                           @RequestParam(name = "firstParticipant")
                                           String firstParticipant,
                                           @Parameter(description = "The second participant")
                                           @RequestParam(name = "secondParticipant")
                                           String secondParticipant) {
    preventCaching(response);
    if (StringUtils.isBlank(firstParticipant) || StringUtils.isBlank(secondParticipant)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the ids of the participants should not be null");
    }
    String currentUser = signedInUserName(request);
    String firstUser = storedUserName(firstParticipant);
    String secondUser = storedUserName(secondParticipant);
    if (!StringUtils.equals(currentUser, firstUser) && !StringUtils.equals(currentUser, secondUser)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a participant can get a direct messaging room");
    }
    Room directMessagingRoom = matrixService.getDirectMessagingRoom(firstUser, secondUser);
    if (directMessagingRoom != null) {
      return buildRoomEntityFromRoom(directMessagingRoom, currentUser);
    } else {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                                        "Could not find a room for participants %s and %s".formatted(firstParticipant,
                                                                                                     secondParticipant));
    }
  }

  @PostMapping
  @Secured("users")
  @Operation(summary = "Gets or creates the Matrix room for the direct messaging", method = "POST", description = "Gets or creates the Matrix room for the direct messaging")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Invalid query input"),
      @ApiResponse(responseCode = "403", description = "Private rooms are deactivated, the caller is not one of the participants, or the room is not the direct messaging room of the two"),
      @ApiResponse(responseCode = "409", description = "The room, or a room between the two participants, is already recorded"),
      @ApiResponse(responseCode = "500", description = "Internal server error"),
      @ApiResponse(responseCode = "503", description = "The room could not be checked on the chat server") })
  public RoomEntity createDirectMessagingRoom(HttpServletRequest request,
                                              @RequestBody(description = "Matrix object to create", required = true)
                                              @org.springframework.web.bind.annotation.RequestBody
                                              Room room) {
    if (StringUtils.isBlank(room.getFirstParticipant()) || StringUtils.isBlank(room.getSecondParticipant())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the ids of the participants should not be null");
    }
    if (StringUtils.isBlank(room.getRoomId())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the id of the room should not be null");
    }
    room.setFirstParticipant(storedUserName(room.getFirstParticipant()));
    room.setSecondParticipant(storedUserName(room.getSecondParticipant()));
    String currentUserName = signedInUserName(request);
    if (!StringUtils.equals(currentUserName, room.getFirstParticipant())
        && !StringUtils.equals(currentUserName, room.getSecondParticipant())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only a participant can record a direct messaging room");
    }
    if (room.getFirstParticipant().equals(room.getSecondParticipant())) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "the participants should be two different users");
    }
    if (!this.matrixService.loadChatSettings().isPrivateRoomsEnabled()) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Chat private rooms are deactivated in the system");
    }
    Room recordedRoom = recordDirectMessagingRoom(room, currentUserName);
    return buildRoomEntityFromRoom(recordedRoom, currentUserName);
  }

  /**
   * Records a direct messaging room, and answers 503 when the chat server could
   * not be asked about it, 500 on any other failure.
   *
   * @param room the room, with its two participants
   * @param userName the participant who records it
   * @return the recorded room
   */
  private Room recordDirectMessagingRoom(Room room, String userName) {
    try {
      return matrixService.createDirectMessagingRoom(room, userName);
    } catch (ObjectAlreadyExistsException objectAlreadyExists) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, objectAlreadyExists.getMessage());
    } catch (IllegalAccessException e) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, e.getMessage());
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ROOM_NOT_RECORDED);
    } catch (IOException | MatrixException | MatrixUnauthorizedException e) {
      LOG.warn("Could not check a direct messaging room on the chat server", e);
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, ROOM_NOT_RECORDED);
    } catch (Exception e) {
      LOG.error("Could not record a direct messaging room", e);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, ROOM_NOT_RECORDED);
    }
  }

  /**
   * This API is used by Matrix server to notify the Meeds server that a user has
   * a new notification This API is used as a Push Gateway for Matrix server
   * <p>
   * This mapping, like the class's, declares no {@code produces} nor
   * {@code consumes} condition: Spring checks them before the method runs, and
   * answers 406 to an {@code Accept} header that excludes the produced type, or
   * 415 to a {@code Content-Type} outside the consumed ones or missing. Synapse
   * re-sends a push it gets no 2xx answer for, and holds every later push of
   * that pusher behind it. Each 200 answer sets its content type itself
   * ({@code jsonAnswer}), which Spring writes whatever the {@code Accept}
   * header.
   * 
   * @param notification the content of the notification received from Matrix
   *          server
   * @return the JSON answer listing the rejected pushKeys on Matrix
   */
  @PostMapping("notify")
  @Operation(summary = "Receives push notification from Matrix", method = "POST", description = "Receives push notification from Matrix")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Invalid query input"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<String> notify(@RequestBody(description = "Notification received from Matrix", required = true)
  @org.springframework.web.bind.annotation.RequestBody
  String notification) {

    JsonGeneratorImpl jsonGenerator = new JsonGeneratorImpl();
    try {
      JsonValue jsonValue = jsonGenerator.createJsonObjectFromString(notification);
      JsonValue notifJsonValue = jsonValue == null ? null : jsonValue.getElement("notification");
      JsonValue devices = notifJsonValue == null ? null : notifJsonValue.getElement("devices");
      // a push without a device or a pushkey has nothing to deliver and nothing
      // to retry: it is answered like any push that is ignored
      if (devices != null && devices.getElements().hasNext()) {
        JsonValue device = devices.getElements().next();
        JsonValue pushKeyElement = device.getElement("pushkey");
        String pushKey = pushKeyElement == null ? null : pushKeyElement.getStringValue();
        JsonValue appId = device.getElement("app_id");
        if (appId != null && AGENT_PUSHER_APP_ID.equals(appId.getStringValue())) {
          return jsonAnswer(onAgentPush(notifJsonValue, pushKey));
        }
        if (StringUtils.isNotBlank(pushKey)) {
          String rejectedAnswer = onUserPush(notifJsonValue, pushKey);
          if (rejectedAnswer != null) {
            return jsonAnswer(rejectedAnswer);
          }
        }
      }
      return jsonAnswer("""
          {
            "rejected": []
          }
          """);
    } catch (Exception e) {
      LOG.error("Problem parsing notification received from Matrix", e);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR);
    }

  }

  @PostMapping("linkRoom")
  @Secured("users")
  @Operation(summary = "Set the matrix room bound to the current space", method = "POST", description = "Set the id of the matrix room bound to the current space")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Invalid query input"),
      @ApiResponse(responseCode = "403", description = "The user cannot manage the space"),
      @ApiResponse(responseCode = "404", description = "The space was not found"),
      @ApiResponse(responseCode = "409", description = "The space already has a room (whatever its status), or the room is already in use"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public boolean linkSpaceToRoom(HttpServletRequest request, @RequestParam("spaceGroupId")
  String spaceGroupId, @RequestParam(name = "roomId")
  String roomId, @RequestParam(name = "create", required = false)
  Boolean create) {
    if (StringUtils.isBlank(spaceGroupId)) {
      LOG.error("Could not connect the space to a team, space name is missing");
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "space group Id is required");
    }

    Space space = spaceService.getSpaceByGroupId("/spaces/" + spaceGroupId);

    if (space == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "space with group Id " + spaceGroupId + " was not found");
    }

    if (!spaceService.canManageSpace(space, request.getRemoteUser())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                                        "Current user does not have the needed privileges to link a room to the space");
    }

    if (StringUtils.isBlank(roomId) ? !Boolean.TRUE.equals(create) : !MatrixRoomIdUtils.isLocalRoomId(roomId)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                                        "roomId must be a room id of the Matrix server of the platform, or empty with create=true");
    }

    Room room = matrixService.getRoomBySpace(space, true);
    if (room != null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "space with group Id " + spaceGroupId + " already has a room");
    }
    if (StringUtils.isNotBlank(roomId) && matrixService.isRoomIdInUse(roomId)) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "the room is already linked to a space or to a direct message");
    }

    if (StringUtils.isBlank(roomId)) {
      try {
        roomId = matrixService.createRoomForSpaceOnMatrix(space);
      } catch (Exception e) {
        LOG.error("Could not link space {} to Matrix room {}", spaceGroupId, roomId, e);
        throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                          "Could not link space " + spaceGroupId + " to Matrix room " + roomId + " : "
                                              + e.getMessage());
      }
    }

    room = matrixService.linkSpaceToMatrixRoom(space, roomId);
    return room != null;
  }

  @GetMapping("dmRooms")
  @Secured("users")
  @Operation(summary = "Get all the matrix rooms used for direct messaging of a defined user", method = "GET", description = "Get all the matrix rooms used for direct messaging of a defined user")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Invalid query input"),
      @ApiResponse(responseCode = "403", description = "The list of another user is not readable"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public Map<String, String[]> getUserDirectMessagingRooms(HttpServletRequest request,
                                                           HttpServletResponse response,
                                                           @Parameter(description = "The user")
                                                           @RequestParam(name = "user")
                                                           String user) {
    preventCaching(response);
    if (!StringUtils.equals(request.getRemoteUser(), user)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only the user can list their direct messaging rooms");
    }

    String currentUser = signedInUserName(request);
    Map<String, String[]> userDMRooms = new HashMap<>();
    List<Room> rooms = matrixService.getMatrixDMRoomsOfUser(currentUser);
    for (Room dmRoom : rooms) {
      Identity userIdentity;
      if (dmRoom.getFirstParticipant().equals(currentUser)) {
        userIdentity = identityManager.getOrCreateUserIdentity(dmRoom.getSecondParticipant());
      } else {
        userIdentity = identityManager.getOrCreateUserIdentity(dmRoom.getFirstParticipant());
      }
      if (userIdentity != null) {
        String userMatrixId = "@" + userIdentity.getProfile().getProperty(USER_MATRIX_ID) + ":"
            + PropertyManager.getProperty(MATRIX_SERVER_NAME);
        userDMRooms.put(userMatrixId, new String[] { dmRoom.getRoomId() });
      }
    }
    return userDMRooms;
  }

  @GetMapping("byRoom")
  @Secured("users")
  @Operation(summary = "Get the space linked to the specified matrix room", method = "GET", description = "Get the space linked to the specified matrix room")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "404", description = "Room not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public String getByRoomId(HttpServletRequest request,
                            HttpServletResponse response,
                            @Parameter(description = "The room Id")
                            @RequestParam(name = "roomId")
                            String roomId) {
    preventCaching(response);
    if (StringUtils.isNotBlank(roomId)) {
      roomId = MatrixRoomIdUtils.toStoredRoomId(roomId);
    }
    String currentUserName = signedInUserName(request);
    Room room = matrixService.getById(roomId);
    if (room == null || !matrixService.canAccess(room, currentUserName)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no room with this ID");
    } else {
      if (room.getSpaceId() != null) {
        Space space = spaceService.getSpaceById(room.getSpaceId());
        if (space != null) {
          return identityManager.getOrCreateSpaceIdentity(space.getPrettyName()).getId();
        } else {
          throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no space with ID " + room.getSpaceId());
        }
      } else {
        if (room.getFirstParticipant().equals(currentUserName)) {
          return identityManager.getOrCreateUserIdentity(room.getSecondParticipant()).getId();
        } else {
          return identityManager.getOrCreateUserIdentity(room.getFirstParticipant()).getId();
        }
      }
    }
  }

  @GetMapping("search")
  @Secured("users")
  @Operation(summary = "Search chat messages", method = "GET",
             description = "Full-text search the current user's chat messages, optionally scoped to one conversation")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Invalid query parameter"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<List<ChatSearchResult>> searchMessages(HttpServletRequest request,
                                                               @Parameter(description = "Free-text search term")
                                                               @RequestParam(name = "query")
                                                               String query,
                                                               @Parameter(description = "Optional room id to scope the search")
                                                               @RequestParam(name = "conversationId", required = false)
                                                               String conversationId,
                                                               @Parameter(description = "Maximum number of hits")
                                                               @RequestParam(name = "limit", required = false, defaultValue = "20")
                                                               int limit) {
    if (StringUtils.isBlank(query)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "query parameter is required");
    }
    String userName = signedInUserName(request);
    List<ChatSearchResult> results = matrixService.searchChatMessages(userName, query, conversationId, limit);
    // Enrich each hit with the conversation avatar for the UI, reusing the same
    // resolution as the room list (buildRoomEntityFromRoom -> updateRoomEntity).
    Map<String, RoomEntity> roomEntities = new HashMap<>();
    for (ChatSearchResult result : results) {
      RoomEntity roomEntity = roomEntities.computeIfAbsent(result.getConversationId(), id -> {
        Room room = matrixService.getById(id, true);
        return room == null ? null : buildRoomEntityFromRoom(room, userName);
      });
      if (roomEntity != null) {
        result.setAvatarUrl(roomEntity.getAvatarUrl());
        result.setDirectChat(roomEntity.isDirectChat());
        if (StringUtils.isBlank(result.getConversationTitle()) && StringUtils.isNotBlank(roomEntity.getName())) {
          // The service resolves titles from the user's conversation list, which misses rooms it
          // does not track (a direct message opened from another Matrix client, a room not synced
          // yet…). The room entity carries the same display name the room list shows — the space
          // name, or the other member's full name for a direct chat — so use it rather than
          // letting the UI fall back to the raw Matrix room id.
          result.setConversationTitle(roomEntity.getName());
        }
      }
    }
    return ResponseEntity.ok().body(results);
  }

  @GetMapping("byRoomId")
  @Secured("users")
  @Operation(summary = "Get the room by Id", method = "GET", description = "Get the room by Id")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "The room Id is missing"),
      @ApiResponse(responseCode = "404", description = "The room doesn't exist or the user cannot access it"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<RoomEntity> getRoomById(HttpServletRequest request,
                                                HttpServletResponse response,
                                                @Parameter(description = "The room Id")
                                                @RequestParam(name = "roomId")
                                                String roomId) {
    preventCaching(response);
    if (StringUtils.isBlank(roomId)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "roomId parameter is required");
    }
    String userName = signedInUserName(request);
    Room room = matrixService.getById(roomId);
    if (room == null || !matrixService.canAccess(room, userName)) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    RoomEntity roomEntity = buildRoomEntityFromRoom(room, userName, request.getRemoteUser());
    return ResponseEntity.ok().body(roomEntity);
  }

  @GetMapping("spaceRoom")
  @Secured("users")
  @Operation(summary = "Get the room by Id", method = "GET", description = "Get the room by Id")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "403", description = "The user cannot access the space"),
      @ApiResponse(responseCode = "404", description = "The space has no chat room"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<RoomEntity> getRoomBySpaceId(HttpServletRequest request,
                                                     HttpServletResponse response,
                                                     @Parameter(description = "The room Id")
                                                     @RequestParam(name = "spaceId")
                                                     long spaceId) {
    preventCaching(response);
    String userName = request.getRemoteUser();
    Space space = spaceService.getSpaceById(spaceId);
    if (space == null || !spaceService.canViewSpace(space, userName)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, SPACE_ACCESS_REFUSED);
    }
    Room room;
    if (spaceService.canManageSpace(space, userName)) {
      room = matrixService.getRoomBySpace(space, true);
    } else {
      room = matrixService.getRoomBySpace(space);
    }

    if (room == null) {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND);
    }
    RoomEntity roomEntity = buildRoomEntityFromRoom(room, userName);
    return ResponseEntity.ok().body(roomEntity);
  }

  @PostMapping("processRooms")
  @Secured("users")
  @Operation(summary = "Process the list of rooms and add needed information", method = "POST", description = "Process the list of rooms and add needed information")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<RoomList> processRooms(HttpServletRequest request,
                                               @RequestBody(description = "Rooms received from Matrix", required = true)
                                               @org.springframework.web.bind.annotation.RequestBody
                                               RoomList rooms) {
    String userName = signedInUserName(request);
    rooms = processRooms(rooms, userName, request.getRemoteUser());
    return ResponseEntity.ok().body(rooms);
  }

  @PutMapping("setStatus")
  @Secured("users")
  @Operation(summary = "Set the presence status of the user", method = "PUT", description = "Set the presence status of the user")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<String> updatePresenceStatus(@RequestBody(description = "Rooms received from Matrix", required = true)
  @org.springframework.web.bind.annotation.RequestBody
  Presence presence) {
    String presenceStatus = matrixService.updateUserPresence(presence.getUserIdOnMatrix(),
                                                             presence.getPresence(),
                                                             presence.getStatusMessage());
    return ResponseEntity.ok().body(presenceStatus);
  }

  @PostMapping(value = "sync", consumes = MediaType.APPLICATION_JSON_VALUE)
  @Secured("administrators")
  @Operation(summary = "Synchronize the users and spaces with Matrix", method = "POST", description = "Synchronize the users and spaces with the Matrix server. Accepts only a POST whose content type is application/json")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "405", description = "The request method is not POST"),
      @ApiResponse(responseCode = "415", description = "The content type is not application/json"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<String> syncUsersAndSpaces() {
    try {
      matrixSynchronizationService.synchronizeUsers();
      matrixSynchronizationService.synchronizeSpaces();
      return ResponseEntity.ok().body("Synchronization finished for users and spaces with Matrix server");
    } catch (Exception e) {
      LOG.error("Could not synchronise users and spaces", e);
      return ResponseEntity.internalServerError()
                           .body("An error occurred when synchronizing users and spaces with Matrix server");
    }
  }

  @GetMapping("participant/{userId}")
  @Secured("users")
  @Operation(summary = "Get participant info including its created matrix id using its user Id", method = "GET", description = "Get participant info including its created matrix id using its user Id")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "404", description = "User not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<?> getParticipantInfo(@PathVariable("userId")
  String userId) {
    try {
      if (userId == null) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body("user id is mandatory");
      }
      return ResponseEntity.ok().body(buildRoomMember(userId));
    } catch (Exception e) {
      LOG.error("Could not get participant info of userId: {}", userId, e);
      return ResponseEntity.internalServerError().build();
    }
  }

  @PutMapping("enable/{spaceId}")
  @Secured("users")
  @Operation(summary = "Enable the chat for a given space", method = "GET", description = "Enable the chat for a space ")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "404", description = "User not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<String> enableChat(HttpServletRequest request, @PathVariable("spaceId")
  String spaceId) {
    String currentUserName = request.getRemoteUser();

    if (StringUtils.isBlank(spaceId)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Space id is mandatory");
    }
    Space space = spaceService.getSpaceById(spaceId);
    if (!spaceService.canManageSpace(space, currentUserName)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                                        "Current user does not have the needed privileges to enable the chat of the space");
    }
    Room roomToEnable = matrixService.getRoomBySpace(space, true);
    try {
      if (roomToEnable == null) {
        String roomId = matrixService.createRoom(space);
        roomToEnable = matrixService.getById(roomId);
      }
      class EnableChatRunnable implements Runnable {
        @Override
        public void run() {
          ExoContainerContext.setCurrentContainer(PortalContainer.getInstance());
          RequestLifeCycle.begin(PortalContainer.getInstance());
          try {
            matrixService.enableSpaceChat(space, true);
          } catch (ObjectNotFoundException e) {
            LOG.error("Could not enable the room of the space {}", space.getDisplayName(), e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                              "Could not enable the chat for the space with id " + spaceId);
          } finally {
            RequestLifeCycle.end();
          }
        }
      }
      AsyncTaskUtils.runAsync("Enable members in space Thread", new EnableChatRunnable());
      roomToEnable.setStatus(RoomStatus.ENABLE_IN_PROGRESS.name());
      return ResponseEntity.ok().build();
    } catch (Exception e) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                        "Could not enable the chat for the space with id " + spaceId);
    }
  }

  @PutMapping("disable/{spaceId}")
  @Secured("users")
  @Operation(summary = "Enable the chat for a given space", method = "GET", description = "Enable the chat for a space ")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "404", description = "User not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<String> disableChat(HttpServletRequest request, @PathVariable("spaceId")
  String spaceId) {
    String currentUserName = request.getRemoteUser();

    if (StringUtils.isBlank(spaceId)) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Space id is mandatory");
    }
    Space space = spaceService.getSpaceById(spaceId);
    if (!spaceService.canManageSpace(space, currentUserName)) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                                        "Current user does not have the needed privileges to enable the chat of the space");
    }
    Room roomToDisable = matrixService.getRoomBySpace(space, true);
    try {
      if (roomToDisable == null) {
        String roomId = matrixService.createRoom(space);
        roomToDisable = matrixService.getById(roomId, true);
      }
      class EnableChatRunnable implements Runnable {
        @Override
        public void run() {
          ExoContainerContext.setCurrentContainer(PortalContainer.getInstance());
          RequestLifeCycle.begin(PortalContainer.getInstance());
          try {
            matrixService.enableSpaceChat(space, false);
          } catch (ObjectNotFoundException e) {
            LOG.error("Could not disable the room of the space {}", space.getDisplayName(), e);
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                              "Could not disable the chat for the space with id " + spaceId);
          } finally {
            RequestLifeCycle.end();
          }
        }
      }
      AsyncTaskUtils.runAsync("Disable members in space Thread", new EnableChatRunnable());
      roomToDisable.setStatus(RoomStatus.DISABLED_IN_PROGRESS.name());
      return ResponseEntity.ok().build();
    } catch (Exception e) {
      LOG.error("Could not disable the room of the space {}", space.getDisplayName(), e);
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                                        "Could not disable the chat for the space with id " + spaceId);
    }
  }

  @PostMapping("/muteRoom")
  @Secured("users")
  @Operation(summary = "Mute a private room for the current user", description = "Adds a private room to the user's muted list")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Room muted successfully"),
      @ApiResponse(responseCode = "400", description = "Missing or invalid parameters"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<String> muteRoom(HttpServletRequest request,
                                         @Parameter(description = "ID of the room to mute")
                                         @RequestParam(name = "roomId")
                                         String roomId) {

    String userName = signedInUserName(request);
    if (StringUtils.isBlank(roomId)) {
      return ResponseEntity.badRequest().body("roomId parameter is required");
    }
    try {
      chatNotificationService.toggleMutePrivateRoom(userName, roomId);
      return ResponseEntity.ok("Room muted successfully");
    } catch (Exception e) {
      LOG.error("Error muting room {} for user {}", roomId, userName, e);
      return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("Failed to mute room");
    }
  }

  @PostMapping("rooms/{roomId}/read")
  @Secured("users")
  @Operation(summary = "Marks a room as read up to an event for the current user", method = "POST",
             description = "Server-side read anchor: posts the Matrix read receipt with the user's identity, records the read watermark and cancels the pending push popups")
  @ApiResponses(value = { @ApiResponse(responseCode = "204", description = "Room marked as read"),
      @ApiResponse(responseCode = "400", description = "Invalid parameters"),
      @ApiResponse(responseCode = "403", description = "Not a member of the room"),
      @ApiResponse(responseCode = "500", description = "The Matrix read receipt could not be posted (matrix.markRoomAsRead.receiptNotPosted): nothing was marked read") })
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void markRoomAsRead(HttpServletRequest request,
                             @PathVariable("roomId")
                             String roomId,
                             @RequestParam("eventId")
                             String eventId,
                             @RequestParam(value = "ts", required = false)
                             Long readTimestamp) {
    try {
      chatNotificationService.markRoomAsRead(signedInUserName(request), roomId, eventId, readTimestamp);
    } catch (IllegalAccessException e) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, e.getMessage());
    } catch (IllegalArgumentException e) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
    } catch (IllegalStateException e) {
      throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, e.getMessage());
    }
  }

  @GetMapping("findId/{userId}")
  @Secured("users")
  @Operation(summary = "Get the matrix ID of a user", method = "GET", description = "Get the matrix ID of a user")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "404", description = "User not found"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<String> getMatrixId(@PathVariable("userId")
  String userId) {
    if (userId == null) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "user id is mandatory");
    }
    String matrixId = matrixService.getMatrixIdForUser(userId);
    if (StringUtils.isNotBlank(matrixId)) {
      return ResponseEntity.ok().body(matrixId);
    } else {
      throw new ResponseStatusException(HttpStatus.NOT_FOUND, "There is no Matrix account for the user " + userId);
    }
  }

  @GetMapping(value = "spaceChatSetting/{spaceId}", produces = MediaType.APPLICATION_JSON_VALUE)
  @Secured("users")
  @Operation(summary = "Get the status of the Chat on this space", method = "GET", description = "Get the status of the Chat on this space")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "The space Id is missing"),
      @ApiResponse(responseCode = "403", description = "The user cannot access the space"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public String getChatAuthorizationStatus(HttpServletRequest request,
                                           HttpServletResponse response,
                                           @PathVariable("spaceId")
                                           long spaceId) {
    preventCaching(response);
    if (spaceId == 0) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "space id is mandatory");
    }
    Space space = spaceService.getSpaceById(spaceId);
    if (space == null || !spaceService.canViewSpace(space, request.getRemoteUser())) {
      throw new ResponseStatusException(HttpStatus.FORBIDDEN, SPACE_ACCESS_REFUSED);
    }

    Room spaceRoom = matrixService.getRoomBySpace(space);

    boolean chatAuthorizedForSpace = matrixService.isChatAuthorizedByAdministration(space)
        && (spaceRoom != null || matrixService.isChatAuthorizedForSpaceTemplate(space));

    return """
        {
          "chatAuthorizedForSpace": %s
        }
        """.formatted(chatAuthorizedForSpace);
  }

  /**
   * @param request the request of a signed-in user
   * @return the name the platform stores for this user, which the participants of
   *         a recorded room are compared with
   */
  private String signedInUserName(HttpServletRequest request) {
    return storedUserName(request.getRemoteUser());
  }

  /**
   * @param userName a user name, in any case the user directory accepts
   * @return the user name as the platform stores it, the given one when no user
   *         has it
   */
  private String storedUserName(String userName) {
    Identity identity = identityManager.getOrCreateUserIdentity(userName);
    return identity == null ? userName : identity.getRemoteId();
  }

  /**
   * Makes no cache keep an answer that depends on the user who asks, whatever
   * its status.
   *
   * @param response the response, which gets {@code Cache-Control: no-store}
   */
  private static void preventCaching(HttpServletResponse response) {
    response.setHeader(HttpHeaders.CACHE_CONTROL, CacheControl.noStore().getHeaderValue());
  }

  /**
   * Builds a 200 answer with a JSON body.
   *
   * @param json the JSON body of the answer
   * @return the answer, of content type {@code application/json}
   */
  private static ResponseEntity<String> jsonAnswer(String json) {
    return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(json);
  }

  /**
   * Answers the push of a digital worker's pusher. A key the pusher service
   * does not accept ({@link MatrixAgentPusherService#getPushableLogin}) is
   * rejected, and Synapse then deletes that pusher. Every other outcome, a
   * failure included, answers that nothing is rejected: an error answer would
   * make Synapse retry this event before any later one of the worker's.
   *
   * @param notification the {@code notification} object of the push
   * @param pushKey the pusher's key
   * @return the JSON answer
   */
  private String onAgentPush(JsonValue notification, String pushKey) {
    try {
      String login = agentPusherService.getPushableLogin(pushKey);
      if (login == null) {
        // the endpoint is unauthenticated: a forged key must not fill the log
        LOG.debug("Worker pusher key rejected");
        return REJECTED_ANSWER_FORMAT.formatted(JSONObject.quote(pushKey));
      }
      String roomId = notification.getElement("room_id") == null ? "" : notification.getElement("room_id").getStringValue();
      String eventId = notification.getElement("event_id") == null ? "" : notification.getElement("event_id").getStringValue();
      if (StringUtils.isNotBlank(eventId) && StringUtils.isNotBlank(roomId)) {
        chatNotificationService.onAgentPushReceived(eventId, roomId, login);
      }
    } catch (Exception e) {
      LOG.warn("Problem handling a worker push received from Matrix", e);
    }
    return NOTHING_REJECTED_ANSWER;
  }

  /**
   * Handles the push of a user's browser: the push key is the session JWT of
   * that browser.
   *
   * @param notification the notification received from Matrix
   * @param pushKey the push key of the device
   * @return the push gateway answer rejecting the push key when it can never be
   *         used again, null otherwise
   */
  private String onUserPush(JsonValue notification, String pushKey) {
    // a secret that is unset or too short is a server problem, not the push
    // key's: it is built outside the parse below and stays an error, or every
    // pusher would be unregistered
    SecretKey signingKey = Keys.hmacShaKeyFor(PropertyManager.getProperty(MATRIX_JWT_SECRET).getBytes());
    String usernameOnMatrix;
    try {
      Jws<Claims> jws = Jwts.parser().setSigningKey(signingKey).build().parseClaimsJws(pushKey);
      usernameOnMatrix = String.valueOf(jws.getBody().getSubject());
    } catch (JwtException invalidPushKey) {
      // expired, signed with another secret (a longer one included, which the
      // current key cannot verify), or not a JWT: it can never be used again,
      // Matrix must unregister it, an HTTP error holds the pusher's later pushes
      LOG.debug("Push key rejected: {}", invalidPushKey.getClass().getSimpleName());
      return REJECTED_ANSWER_FORMAT.formatted(JSONObject.quote(pushKey));
    }
    String userName = findPushUser(usernameOnMatrix);
    if (StringUtils.isNotBlank(userName)) {
      String roomId = "";
      if (notification.getElement("room_id") != null) {
        roomId = notification.getElement("room_id").getStringValue();
      }
      String eventId = "";
      if (notification.getElement("event_id") != null) {
        eventId = notification.getElement("event_id").getStringValue();
      }
      if (StringUtils.isNotBlank(eventId) && StringUtils.isNotBlank(roomId)) {
        try {
          chatNotificationService.onMatrixPushReceived(eventId, roomId, userName, pushKey);
        } catch (RuntimeException e) {
          // Synapse holds every later push of the pusher behind an event it is
          // answered an error for, for up to 24 h: the event that cannot be handled
          // is dropped and logged. Its mention notification (on site and by mail)
          // and its popup are lost with it, where a retry would have delivered them
          LOG.error("Could not handle the push of the event {} of the room {}", eventId, roomId, e);
        }
      }
    }
    return null;
  }

  private String findPushUser(String usernameOnMatrix) {
    if (StringUtils.isNotBlank(usernameOnMatrix)) {
      String fullUserName = matrixService.getUserFullMatrixID(usernameOnMatrix);
      String userName = matrixService.findUserByMatrixId(fullUserName);
      if (identityManager.identityExisted(OrganizationIdentityProvider.NAME, userName)) {
        return userName;
      }
    }
    return null;
  }

  private RoomEntity buildRoomEntityFromRoom(Room room, String currentUserName) {
    return buildRoomEntityFromRoom(room, currentUserName, currentUserName);
  }

  private RoomEntity buildRoomEntityFromRoom(Room room, String currentUserName, String signedInName) {
    RoomEntity roomEntity = new RoomEntity();
    roomEntity.setId(MatrixRoomIdUtils.toFullRoomId(room.getRoomId()));
    roomEntity.setStatus(room.getStatus());
    if (room.getSpaceId() != null) {
      roomEntity.setSpaceId(room.getSpaceId());
      roomEntity.setDirectChat(false);
      roomEntity.setSpaceId(room.getSpaceId());
    } else if (StringUtils.isNotBlank(room.getFirstParticipant()) && StringUtils.isNotBlank(room.getSecondParticipant())) {
      roomEntity.setDirectChat(true);
      if (room.getFirstParticipant().equals(currentUserName)) {
        roomEntity.setDmMemberId(room.getSecondParticipant());
      } else {
        roomEntity.setDmMemberId(room.getFirstParticipant());
      }
    }
    // Update room entity with data from Meeds server
    return updateRoomEntity(roomEntity, matrixService.getById(roomEntity.getId(), true), currentUserName, signedInName);
  }

  /**
   * Process the Matrix rooms and adds the missing information of users and spaces
   *
   * @param roomList the room list received from Matrix par sync API
   * @param currentUserName the current user, under the name the platform stores
   * @param signedInName the name the current user signed in with, which the mute
   *          of a space is saved under
   * @return the roo List after processing
   */
  public RoomList processRooms(RoomList roomList, String currentUserName, String signedInName) {
    if (roomList == null || roomList.getRooms() == null) {
      throw new IllegalArgumentException("The room list Object is empty");
    }
    if (StringUtils.isBlank(currentUserName)) {
      throw new IllegalArgumentException("The username of the current user is mandatory");
    }

    List<String> spaceIds = spaceService.getMemberSpacesIds(currentUserName, 0, -1);

    List<RoomEntity> processedRooms = new ArrayList<>();
    for (int index = 0; index < roomList.getRooms().size(); index++) {
      RoomEntity room = roomList.getRooms().get(index);
      Room matrixRoom = matrixService.getById(room.getId(), true);
      // the list holds the rooms the user can access
      if (matrixRoom == null || !matrixService.canAccess(matrixRoom, currentUserName)) {
        // the unread messages of a room left out of the list are not counted
        roomList.setTotalUnreadMessages(Math.max(0, roomList.getTotalUnreadMessages() - room.getUnreadMessages()));
        continue;
      }
      room = updateRoomEntity(room, matrixRoom, currentUserName, signedInName);
      if (room.isMuted()) {
        roomList.setTotalUnreadMessages(Math.max(0, roomList.getTotalUnreadMessages() - room.getUnreadMessages()));
      }
      if (!room.isDirectChat()) {
        spaceIds.remove(String.valueOf(room.getSpaceId()));
      }
      ChatSettingsEntity chatSettings = matrixService.loadChatSettings();
      if (RoomStatus.ENABLED.name().equals(room.getStatus())
          && (chatSettings == null || (room.isDirectChat() && chatSettings.isPrivateRoomsEnabled()) || (!room.isDirectChat()
              && chatSettings.isSpaceRoomsEnabled() && matrixService.isChatAuthorizedForSpace(room.getSpaceId())))) {
        processedRooms.add(room);
      } else {
        // Substract the unread messages from disabled chat rooms
        roomList.setTotalUnreadMessages(Math.max(0, roomList.getTotalUnreadMessages() - room.getUnreadMessages()));
      }

    }
    if (!spaceIds.isEmpty()) {
      for (String spaceId : spaceIds) {
        Room missingRoom = matrixService.getRoomBySpaceId(Long.valueOf(spaceId));
        if (missingRoom != null) {
          RoomEntity missingRoomEntity = buildRoomEntityFromRoom(missingRoom, currentUserName, signedInName);
          if (missingRoomEntity != null) {
            processedRooms.addFirst(missingRoomEntity);
          }
        }
      }
    }

    roomList.setRooms(processedRooms);
    return roomList;
  }

  private RoomEntity updateRoomEntity(RoomEntity room, Room matrixRoom, String currentUserName, String signedInName) {
    if (matrixRoom != null) {
      if (matrixRoom.getSpaceId() != null) {
        Space space = spaceService.getSpaceById(matrixRoom.getSpaceId());
        UserSettingService userSettingService = CommonsUtils.getService(UserSettingService.class);
        // the mute of a space is saved under the name the user signed in with
        UserSetting userSetting = userSettingService.get(signedInName);
        if (space != null) {
          room.setName(space.getDisplayName());
          room.setAvatarUrl(space.getAvatarUrl());
          room.setSpaceId(matrixRoom.getSpaceId());
          room.setPrettyName(space.getPrettyName());
          room.setMuted(userSetting != null && userSetting.isSpaceMuted(Long.parseLong(space.getId())));
          room.setDirectChat(false);
          ArrayList<Member> members = new ArrayList<>();
          Arrays.stream(space.getMembers()).forEach(member -> members.add(buildRoomMember(member)));
          room.setMembers(members);
        }
      } else if (StringUtils.isNotBlank(matrixRoom.getFirstParticipant())
          && StringUtils.isNotBlank(matrixRoom.getSecondParticipant())) {
        Identity identity = null;
        if (matrixRoom.getFirstParticipant().equals(currentUserName)) {
          identity = identityManager.getOrCreateUserIdentity(matrixRoom.getSecondParticipant());
        } else if (matrixRoom.getSecondParticipant().equals(currentUserName)) {
          identity = identityManager.getOrCreateUserIdentity(matrixRoom.getFirstParticipant());
        }
        if (identity != null) {
          room.setName(identity.getProfile().getFullName());
          room.setAvatarUrl(identity.getProfile().getAvatarUrl());
          room.setUserId(identity.getRemoteId());
          room.setIdentityId(identity.getId());
          room.setDmMemberId(identity.getRemoteId());
          room.setMuted(chatNotificationService.isPrivateRoomMutedForUser(currentUserName, room.getId()));
          room.setExternal(identity.isExternal());
          room.setEnabledUser(identity.isEnable());
          room.setDeletedUser(identity.isDeleted());
          room.setMatrixId((String) identity.getProfile().getProperty(USER_MATRIX_ID));
        }
      }
      room.setStatus(matrixRoom.getStatus());
      // Add update Date
      if (room.getUpdated() == 0) {
        room.setUpdated(System.currentTimeMillis());
      }
      return room;
    } else {
      return null;
    }
  }

  private Member buildRoomMember(String userName) {
    Identity identity = identityManager.getOrCreateUserIdentity(userName);
    if (identity == null || identity.getProfile() == null) {
      return null;
    }
    Member member = new Member();
    member.setId(identity.getId());
    member.setUserId(userName);
    member.setMatrixId((String) identity.getProfile().getProperty(USER_MATRIX_ID));
    return member;
  }

}
