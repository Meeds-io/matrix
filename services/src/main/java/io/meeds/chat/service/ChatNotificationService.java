/*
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

import io.meeds.chat.constant.ChatRoomKind;
import io.meeds.chat.model.ChatRoomMention;
import io.meeds.social.core.identity.service.AccountKindService;
import org.exoplatform.services.listener.ListenerService;
import com.fasterxml.jackson.core.type.TypeReference;
import io.meeds.chat.model.MatrixMessage;
import io.meeds.chat.model.Room;
import io.meeds.portal.permlink.model.PermanentLinkObject;
import io.meeds.portal.permlink.service.PermanentLinkService;
import io.meeds.pwa.model.PwaDirectNotificationBuilder;
import io.meeds.pwa.model.PwaNotificationAction;
import io.meeds.pwa.model.PwaNotificationMessage;
import io.meeds.pwa.service.PwaNotificationService;
import io.meeds.social.space.plugin.SpacePermanentLinkPlugin;
import io.meeds.social.util.JsonUtils;
import org.apache.commons.lang3.StringUtils;
import org.exoplatform.commons.api.notification.NotificationContext;
import org.exoplatform.commons.api.notification.model.PluginKey;
import org.exoplatform.commons.api.notification.model.UserSetting;
import org.exoplatform.commons.api.notification.service.setting.UserSettingService;
import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.api.settings.SettingValue;
import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.commons.api.settings.data.Context;
import org.exoplatform.commons.api.settings.data.Scope;
import org.exoplatform.commons.notification.impl.NotificationContextImpl;
import org.exoplatform.commons.utils.CommonsUtils;
import org.exoplatform.portal.config.UserPortalConfigService;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;
import org.exoplatform.services.resources.LocaleConfig;
import org.exoplatform.services.resources.ResourceBundleService;
import org.exoplatform.services.user.UserStateModel;
import org.exoplatform.services.user.UserStateService;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.space.model.Space;
import org.exoplatform.social.core.space.spi.SpaceService;
import org.exoplatform.ws.frameworks.json.impl.JsonException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

import static io.meeds.chat.service.utils.MatrixConstants.*;
import static io.meeds.pwa.service.PwaNotificationService.*;

/**
 * This service creates and manages all different notifications related to the
 * chat application
 */
@Service
public class ChatNotificationService {
  private static final Log          LOG                          = ExoLogger.getLogger(ChatNotificationService.class);
  @Autowired
  private MatrixService             matrixService;

  @Autowired
  private IdentityManager           identityManager;

  @Autowired
  private SpaceService              spaceService;

  @Autowired
  ResourceBundleService             resourceBundleService;

  @Autowired
  private PwaNotificationService    pwaNotificationService;

  @Autowired
  private PermanentLinkService      permanentLinkService;

  @Autowired
  private UserPortalConfigService   portalConfigService;

  @Autowired
  private SettingService            settingService;

  @Autowired
  private ListenerService           listenerService;

  @Autowired
  private AccountKindService        accountKindService;

  private static UserStateService   userStateService;

  private static UserSettingService userSettingService;

  public static String              IN_KEY                       = "matrix.words.in";

  private static final String       USER_STATUS_DO_NOT_DISTURB   = "donotdisturb";

  public static final Scope         USER_CHAT_NOTIFICATION_SCOPE = Scope.APPLICATION.id("ChatNotificationSettings");

  public static final String        MUTED_ROOMS                  = "mutedRooms";

  /**
   * Default delay a message must stay unread before a device pops it, applied
   * when the device defines no delay of its own.
   */
  public static final long          DEFAULT_UNREAD_DELAY_SECONDS = 300;

  public static final String        CHAT_NOTIFICATION_KIND       = "chat";

  public static final String        SENDS_YOU_A_CHAT_KEY         = "matrix.notification.sendsYouAChat";

  public static final String        MORE_MESSAGES_KEY            = "matrix.notification.moreMessages";

  public static final String        MARK_READ_ACTION             = "markRead";

  public static final String        MARK_READ_LABEL_KEY          = "pwa.notification.action.markAsRead";

  /**
   * In-page action of a room popup click (DOM event name the chat quick-actions
   * bundle listens to, see {@code Constants.js ACTION_OPEN_CHAT_ROOM_FROM_PUSH})
   */
  public static final String        OPEN_ROOM_CLIENT_ACTION      = "meeds-chat-open-room-from-push";

  private static final String       MATRIX_ROOM_ID_PARAM         = "roomId";

  private static final String       MATRIX_MESSAGE_PARAM         = "message";

  public static final String        READ_WATERMARK_KEY_PREFIX    = "readWatermark:";

  private static final int          MAX_PENDING_PER_ROOM         = 100;

  /**
   * A room buffer whose newest message is older than this can no longer fire:
   * the longest delay a device may set is 24 hours. Without it a room nobody
   * reads again keeps its messages for the lifetime of the node.
   */
  private static final long         PENDING_RETENTION_MS         = 25l * 60 * 60 * 1000;

  private static final long         PENDING_SWEEP_INTERVAL_MS    = 60l * 60 * 1000;

  private static final Map<String, String> DEFAULT_LABELS        =
                                                          Map.of(SENDS_YOU_A_CHAT_KEY, "{0} sends you a chat",
                                                                 MORE_MESSAGES_KEY, "And {0} more messages",
                                                                 IN_KEY, "in",
                                                                 MARK_READ_LABEL_KEY, "Mark as read");

  /**
   * Length of the message preview a popup carries, from the platform-wide push
   * body setting: the admin lever over what shows on a lock screen.
   */
  @Value("${pwa.notifications.maxBodyLength:75}")
  private int                       popupBodyMaxLength;

  private final AtomicLong          lastPendingSweep             = new AtomicLong();

  /**
   * Unread chat messages already handed to the push scheduler, per
   * user|roomId. Node-local by design: the fire-time guard re-reads it, and a
   * node restart only loses the pending popups of one delay window — the
   * in-app experience is unaffected.
   */
  private final Map<String, PendingRoomMessages> pendingMessages = new ConcurrentHashMap<>();

  /**
   * Single entry point of the Synapse push-gateway callback for one recipient:
   * resolves the event once server-side, then dispatches — a mention
   * additionally produces the standard on-site/mail notification (its push is
   * opted out), and every message schedules a deferred self-contained popup
   * per subscribed device, cancelled at fire time if read meanwhile. One popup
   * per chatroom: it shows the latest unread message and how many more are
   * unread, replacing the room's previous popup on the device. A space room's
   * event is read with the administrator account, so the recipient must be a
   * member of the space: the pusher key names the recipient, and nothing else
   * in the push proves it may read that room.
   *
   * @param eventId the Matrix event ID
   * @param roomId the Matrix room ID
   * @param userName the recipient platform username
   * @param pushKey the recipient device pushkey (JWT), used to resolve private
   *          room events
   */
  public void onMatrixPushReceived(String eventId, String roomId, String userName, String pushKey) {
    sweepStalePendingMessages();
    Room room = matrixService.getById(roomId);
    if (room == null) {
      LOG.debug("Chat push for {} in {}: unknown room, ignored", userName, roomId);
      return;
    }
    if (isOfDeclaredKind(userName)) {
      // a digital worker's mentions reach it through its own pusher only
      LOG.debug("Chat push for {} in {}: account of a declared kind, ignored", userName, roomId);
      return;
    }
    if (room.getSpaceId() != null && !isRoomMember(userName, room)) {
      LOG.debug("Chat push for {} in {}: not a member of the space {}, ignored", userName, roomId, room.getSpaceId());
      return;
    }
    MatrixMessage message = resolveMessage(room, eventId, roomId, pushKey);
    if (message == null) {
      // not an m.room.message event (reaction, state event...) or unresolvable
      LOG.debug("Chat push for {} in {}: event {} not resolvable as a message, ignored", userName, roomId, eventId);
      return;
    }
    String senderUserName = matrixService.findUserByMatrixId(message.getSender());
    if (StringUtils.equals(senderUserName, userName)) {
      LOG.debug("Chat push for {} in {}: own message, ignored", userName, roomId);
      return;
    }
    if (isMentioned(message, userName)) {
      sendMentionNotification(message, room, userName, senderUserName);
    }
    if (!canSendPushNotificationToUser(userName, room)) {
      LOG.debug("Chat push for {} in {}: muted or do-not-disturb, ignored", userName, roomId);
      return;
    }
    if (!pwaNotificationService.canReceiveDirectNotifications(userName, CHAT_NOTIFICATION_KIND)) {
      // nothing can fire (PWA disabled or no subscribed device): don't buffer
      LOG.debug("Chat push for {} in {}: no device can receive chat notifications, ignored", userName, roomId);
      return;
    }
    PendingMessage pending = buildPendingMessage(message, room, senderUserName);
    if (pending == null) {
      LOG.debug("Chat push for {} in {}: pending message could not be built, ignored", userName, roomId);
      return;
    }
    LOG.debug("Chat push for {} in {}: event {} buffered, deferred popup scheduled", userName, roomId, eventId);
    // one atomic step: a concurrent read may evict the room buffer between a
    // lookup and an add, which would orphan the message and lose its popup
    pendingMessages.compute(pendingKey(userName, roomId), (key, buffer) -> {
      PendingRoomMessages roomBuffer = buffer == null ? new PendingRoomMessages() : buffer;
      roomBuffer.add(pending);
      return roomBuffer;
    });
    pwaNotificationService.scheduleDirectNotification(userName,
                                                      CHAT_NOTIFICATION_KIND,
                                                      DEFAULT_UNREAD_DELAY_SECONDS,
                                                      new PwaDirectNotificationBuilder() {
                                                        @Override
                                                        public PwaNotificationMessage build(String subscriptionId) {
                                                          return buildRoomPopup(userName, roomId, subscriptionId, pending.timestamp());
                                                        }

                                                        @Override
                                                        public void onSendFailure(String subscriptionId, PwaNotificationMessage popup) {
                                                          reopenRoomPopup(userName, roomId, subscriptionId, popup);
                                                        }
                                                      });
  }

  /**
   * Marks a room as read for a user up to an event — the server-side read
   * anchor: (1) the {@code m.read} receipt is posted with the user's own Matrix
   * identity so every client converges through sync, (2) the read watermark is
   * recorded durably, (3) the pending popups covered by it are discarded.
   * Idempotent; the watermark only moves forward.
   *
   * @param userName the platform user
   * @param roomId the Matrix room id
   * @param eventId the event read up to (high-water mark)
   * @param readTimestamp the timestamp of that event when known, else now
   * @throws ObjectNotFoundException when the room is unknown
   * @throws IllegalAccessException when the user is not a member of the room
   */
  public void markRoomAsRead(String userName, String roomId, String eventId, Long readTimestamp) throws ObjectNotFoundException,
                                                                                                 IllegalAccessException {
    if (StringUtils.isAnyBlank(userName, roomId, eventId)) {
      throw new IllegalArgumentException("matrix.markRoomAsRead.invalidParameters");
    }
    Room room = matrixService.getById(roomId);
    if (room == null) {
      throw new ObjectNotFoundException("Room " + roomId + " not found");
    }
    if (!isRoomMember(userName, room)) {
      throw new IllegalAccessException("User " + userName + " is not a member of room " + roomId);
    }
    long watermark = resolveReadWatermark(userName, room, eventId, readTimestamp);
    if (!matrixService.markRoomAsRead(userName, room.getRoomId(), eventId)) {
      // the receipt is the read anchor: without it nothing is marked read
      throw new IllegalStateException("matrix.markRoomAsRead.receiptNotPosted");
    }
    saveReadWatermark(userName, roomId, watermark);
    clearPendingMessages(userName, roomId, watermark);
    // popups already displayed on other devices close from the receipt those
    // devices receive through sync — never through a push showing nothing
  }

  /**
   * Discards the pending popups of a room up to a timestamp: their deferred
   * sends are cancelled at fire time. Called when the room is read up to that
   * point (read-anchor story).
   *
   * @param userName the recipient platform username
   * @param roomId the Matrix room ID
   * @param upToTimestamp read watermark (inclusive)
   */
  public void clearPendingMessages(String userName, String roomId, long upToTimestamp) {
    // an emptied buffer leaves the map: read rooms cost nothing, and the next
    // message starts a fresh batch on every device
    pendingMessages.computeIfPresent(pendingKey(userName, roomId), (key, pending) -> {
      pending.removeUpTo(upToTimestamp);
      return pending.isEmpty() ? null : pending;
    });
  }

  /**
   * The watermark is compared against the {@code origin_server_ts} of buffered
   * messages, so it has to be on the Matrix server's clock: the event's own
   * timestamp, read back from the server. A caller's timestamp is only a
   * fallback, and never moves the watermark past "now" — a future value would
   * silence the room for good.
   */
  private long resolveReadWatermark(String userName, Room room, String eventId, Long readTimestamp) {
    MatrixMessage event = matrixService.getRoomEventAsUser(userName, room.getRoomId(), eventId);
    if (event != null && event.getTimeStamp() > 0) {
      return event.getTimeStamp();
    }
    LOG.debug("Event {} of room {} could not be read back: the read watermark falls back to the caller's timestamp",
              eventId,
              room.getRoomId());
    long now = System.currentTimeMillis();
    return readTimestamp == null || readTimestamp <= 0 ? now : Math.min(readTimestamp, now);
  }

  private boolean isRoomMember(String userName, Room room) {
    if (room.getSpaceId() != null) {
      Space space = spaceService.getSpaceById(room.getSpaceId());
      return space != null && spaceService.isMember(space, userName);
    }
    return StringUtils.equals(userName, room.getFirstParticipant()) || StringUtils.equals(userName, room.getSecondParticipant());
  }

  private long getReadWatermark(String userName, String roomId) {
    SettingValue<?> value = settingService.get(Context.USER.id(userName),
                                               USER_CHAT_NOTIFICATION_SCOPE,
                                               READ_WATERMARK_KEY_PREFIX + roomId);
    if (value == null || value.getValue() == null) {
      return 0;
    }
    try {
      return Long.parseLong(String.valueOf(value.getValue()));
    } catch (NumberFormatException e) {
      return 0;
    }
  }

  private void saveReadWatermark(String userName, String roomId, long timestamp) {
    // monotonic: a late or concurrent read never moves the watermark back
    if (timestamp > getReadWatermark(userName, roomId)) {
      settingService.set(Context.USER.id(userName),
                         USER_CHAT_NOTIFICATION_SCOPE,
                         READ_WATERMARK_KEY_PREFIX + roomId,
                         SettingValue.create(String.valueOf(timestamp)));
    }
  }

  /**
   * Entry point of a digital worker's push, called by the push gateway once it
   * verified the worker's pusher key. Hands over to the platform, as the
   * {@code matrix.agent.mentioned} event, a message of a space room that
   * mentions the worker through {@code m.mentions}, is not the worker's own
   * and is not an edit; anything else is ignored.
   * <p>
   * The room kind is decided first, before anything is read from Synapse, and
   * this is the only place the chat add-on decides it for a worker: an unknown
   * room or a disabled one returns at once. A direct message of the worker
   * with one person is handed over by {@link #onAgentDirectMessage} instead.
   * In a space room the worker must be a member of the room's space: the pusher key is
   * the only credential of the push, so the membership is checked here rather
   * than inferred from Synapse pushing only the rooms the account joined.
   * Every Synapse call is bounded, and every failure is logged and swallowed:
   * the push gateway answers a worker's push with a success whatever happens,
   * since Synapse would otherwise retry that event before any later one.
   *
   * @param eventId the Matrix event id
   * @param roomId the Matrix room id
   * @param login the mentioned worker's login
   */
  public void onAgentPushReceived(String eventId, String roomId, String login) {
    Room room = getSpaceRoom(roomId);
    if (room == null) {
      Room directRoom = getDirectRoomOf(roomId, login);
      if (directRoom == null) {
        LOG.debug("Worker push for {} in {}: neither a space room nor one of its direct messages, ignored", login, roomId);
      } else {
        onAgentDirectMessage(eventId, roomId, login, directRoom);
      }
      return;
    }
    try {
      if (!isRoomMember(login, room)) {
        LOG.debug("Worker push for {} in {}: not a member of the space {}, ignored", login, roomId, room.getSpaceId());
        return;
      }
    } catch (Exception e) {
      LOG.warn("Worker push for {} in {}: membership of the space {} could not be read, ignored", login, roomId, room.getSpaceId(), e);
      return;
    }
    MatrixMessage message;
    try {
      message = matrixService.getRoomEventOrThrow(eventId, roomId, MatrixAgentPusherService.SYNAPSE_TIMEOUT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOG.warn("Worker push for {} in {}: event {} read interrupted, ignored", login, roomId, eventId);
      return;
    } catch (Exception e) {
      LOG.warn("Worker push for {} in {}: event {} could not be read, ignored", login, roomId, eventId, e);
      return;
    }
    if (message == null) {
      LOG.debug("Worker push for {} in {}: event {} is not a message, ignored", login, roomId, eventId);
      return;
    }
    String recipientMatrixId = getReceiverMatrixId(login);
    if (StringUtils.isBlank(message.getSender()) || message.getSender().equals(recipientMatrixId)
        || !isUserIncludedInMentions(message, recipientMatrixId) || EDIT_RELATION_TYPE.equals(message.getRelatesToType())) {
      LOG.debug("Worker push for {} in {}: event {} is not a mention to hand over, ignored", login, roomId, eventId);
      return;
    }
    String senderLogin;
    try {
      senderLogin = matrixService.findUserByMatrixIdOrThrow(message.getSender(), MatrixAgentPusherService.SYNAPSE_TIMEOUT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOG.warn("Worker push for {} in {}: sender of event {} lookup interrupted, ignored", login, roomId, eventId);
      return;
    } catch (Exception e) {
      LOG.warn("Worker push for {} in {}: sender of event {} could not be resolved, ignored", login, roomId, eventId, e);
      return;
    }
    ChatRoomMention mention = new ChatRoomMention(ChatRoomKind.SPACE,
                                                  eventId,
                                                  roomId,
                                                  room.getSpaceId(),
                                                  login,
                                                  senderLogin,
                                                  message.getSender(),
                                                  message.getMessageContent(),
                                                  message.getMentionedUsers() == null ? List.of()
                                                                                      : List.copyOf(message.getMentionedUsers()),
                                                  message.getTimeStamp());
    try {
      listenerService.broadcast(AGENT_MENTIONED_EVENT, room, mention);
      LOG.info("Worker {} mentioned in the room of the space {} by {}, handed over", login, room.getSpaceId(), senderLogin);
    } catch (Exception e) {
      LOG.warn("Worker push for {} in {}: event {} could not be handed over", login, roomId, eventId, e);
    }
  }

  /**
   * Tells whether the platform allows private chat between users, as
   * {@link MatrixService#isPrivateChatAllowed()} reads it: a worker answers
   * its direct messages only while it does. False when the settings cannot be
   * read.
   *
   * @return true when private chat is allowed
   */
  private boolean isPrivateChatAllowed() {
    try {
      return matrixService.isPrivateChatAllowed();
    } catch (Exception e) {
      LOG.warn("Chat settings could not be read, a worker direct message is not handed over", e);
      return false;
    }
  }

  /**
   * Hands over, as the {@code matrix.agent.mentioned} event of kind
   * {@link ChatRoomKind#DIRECT}, a message the other participant of a worker's
   * direct message sent in it: every such message is meant for the worker, so
   * no {@code m.mentions} is required. The event is read as the worker, since
   * the administrator account is not a member of a direct message. The
   * worker's own messages, edits, a sender that is not the other participant
   * and a sender with no platform account hand nothing over. Every failure is
   * logged and swallowed, as for a mention.
   *
   * @param eventId the Matrix event id
   * @param roomId the Matrix room id
   * @param login the worker's login
   * @param room the direct message room, the worker one of its participants
   */
  private void onAgentDirectMessage(String eventId, String roomId, String login, Room room) {
    if (!isPrivateChatAllowed()) {
      LOG.debug("Worker direct message push for {} in {}: private chat is switched off, ignored", login, roomId);
      return;
    }
    MatrixMessage message;
    try {
      message = matrixService.getRoomEventAsUserOrThrow(login, eventId, roomId, MatrixAgentPusherService.SYNAPSE_TIMEOUT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOG.warn("Worker direct message push for {} in {}: event {} read interrupted, ignored", login, roomId, eventId);
      return;
    } catch (Exception e) {
      LOG.warn("Worker direct message push for {} in {}: event {} could not be read, ignored", login, roomId, eventId, e);
      return;
    }
    String recipientMatrixId = getReceiverMatrixId(login);
    if (message == null || StringUtils.isBlank(message.getSender()) || message.getSender().equals(recipientMatrixId)
        || EDIT_RELATION_TYPE.equals(message.getRelatesToType())) {
      LOG.debug("Worker direct message push for {} in {}: event {} is not a message to hand over, ignored", login, roomId, eventId);
      return;
    }
    String senderLogin;
    try {
      senderLogin = matrixService.findUserByMatrixIdOrThrow(message.getSender(), MatrixAgentPusherService.SYNAPSE_TIMEOUT);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOG.warn("Worker direct message push for {} in {}: sender of event {} lookup interrupted, ignored", login, roomId, eventId);
      return;
    } catch (Exception e) {
      LOG.warn("Worker direct message push for {} in {}: sender of event {} could not be resolved, ignored",
               login,
               roomId,
               eventId,
               e);
      return;
    }
    String otherParticipant = login.equals(room.getFirstParticipant()) ? room.getSecondParticipant() : room.getFirstParticipant();
    if (senderLogin == null || !senderLogin.equals(otherParticipant)) {
      LOG.debug("Worker direct message push for {} in {}: event {} is not from the other participant, ignored", login, roomId, eventId);
      return;
    }
    if (!matrixService.holdsOnlyItsParticipants(room)) {
      LOG.warn("Worker direct message push for {} in {}: someone else is in the room, ignored", login, roomId);
      return;
    }
    ChatRoomMention directMessage = new ChatRoomMention(ChatRoomKind.DIRECT,
                                                        eventId,
                                                        roomId,
                                                        null,
                                                        login,
                                                        senderLogin,
                                                        message.getSender(),
                                                        message.getMessageContent(),
                                                        message.getMentionedUsers() == null ? List.of()
                                                                                            : List.copyOf(message.getMentionedUsers()),
                                                        message.getTimeStamp());
    try {
      listenerService.broadcast(AGENT_MENTIONED_EVENT, room, directMessage);
      LOG.info("Worker {} sent a direct message by {}, handed over", login, senderLogin);
    } catch (Exception e) {
      LOG.warn("Worker direct message push for {} in {}: event {} could not be handed over", login, roomId, eventId, e);
    }
  }

  /**
   * Finds the enabled direct message whose id is exactly the given one, both
   * normalised, and of which the worker is a participant.
   *
   * @param roomId the Matrix room id, local or full
   * @param login the worker's login
   * @return the room, null when unknown, disabled, a space room, another
   *         pair's direct message or unreadable
   */
  private Room getDirectRoomOf(String roomId, String login) {
    try {
      Room room = StringUtils.isBlank(roomId) ? null : matrixService.getById(roomId);
      if (room == null || room.getSpaceId() != null
          || !matrixService.extractRoomId(room.getRoomId()).equals(matrixService.extractRoomId(roomId))
          || !(login.equals(room.getFirstParticipant()) || login.equals(room.getSecondParticipant()))) {
        return null;
      }
      return room;
    } catch (Exception e) {
      LOG.warn("Room {} could not be resolved, so it gets no worker push", roomId, e);
      return null;
    }
  }

  /**
   * Finds the enabled room of a space whose id is exactly the given one, both
   * normalised: the room lookup matches a prefix.
   *
   * @param roomId the Matrix room id, local or full
   * @return the room, null when unknown, disabled, a direct message or
   *         unreadable
   */
  private Room getSpaceRoom(String roomId) {
    try {
      Room room = StringUtils.isBlank(roomId) ? null : matrixService.getById(roomId);
      if (room == null || room.getSpaceId() == null
          || !matrixService.extractRoomId(room.getRoomId()).equals(matrixService.extractRoomId(roomId))) {
        return null;
      }
      return room;
    } catch (Exception e) {
      LOG.warn("Room {} could not be resolved, so it gets no worker push", roomId, e);
      return null;
    }
  }

  /**
   * Tells whether an account belongs to a kind an add-on declares, from the
   * kind social keeps on its profile, read through the identity cache: the
   * check costs every push to a person no query. False when it cannot be read,
   * which keeps the account on the path of people.
   *
   * @param userName the login
   * @return true for an account of a declared kind
   */
  private boolean isOfDeclaredKind(String userName) {
    try {
      return accountKindService.getDisplayedKind(identityManager.getOrCreateUserIdentity(userName)) != null;
    } catch (Exception e) {
      LOG.debug("Account kind of {} could not be read", userName, e);
      return false;
    }
  }

  private static String pendingKey(String userName, String roomId) {
    return userName + "|" + roomId;
  }

  private MatrixMessage resolveMessage(Room room, String eventId, String roomId, String pushKey) {
    if (room.getSpaceId() != null) {
      return matrixService.getRoomEvent(eventId, roomId, null);
    }
    String accessToken = null;
    try {
      accessToken = matrixService.getAccessToken(pushKey);
    } catch (JsonException | IOException e) {
      LOG.error("Could not get the Matrix access token of the notified device from its pushkey", e);
    } catch (InterruptedException interruptedException) {
      Thread.currentThread().interrupt();
      LOG.error("Could not get the Matrix access token of the notified device from its pushkey", interruptedException);
    }
    if (StringUtils.isBlank(accessToken)) {
      return null;
    }
    try {
      return matrixService.getRoomEvent(eventId, roomId, accessToken);
    } finally {
      matrixService.invalidateAccessToken(accessToken);
    }
  }

  private PendingMessage buildPendingMessage(MatrixMessage message, Room room, String senderUserName) {
    boolean spaceRoom = room.getSpaceId() != null;
    String senderFullName;
    String roomName = null;
    String icon;
    if (spaceRoom) {
      Space space = spaceService.getSpaceById(room.getSpaceId());
      if (space == null) {
        return null;
      }
      Identity senderIdentity = matrixService.findSpaceMemberByMatrixId(message.getSender(), space);
      senderFullName = senderIdentity != null ? senderIdentity.getProfile().getFullName() : message.getSender();
      roomName = space.getDisplayName();
      icon = space.getAvatarUrl();
    } else {
      Identity senderIdentity = identityManager.getOrCreateUserIdentity(senderUserName);
      senderFullName = senderIdentity != null ? senderIdentity.getProfile().getFullName() : message.getSender();
      icon = senderIdentity != null ? senderIdentity.getProfile().getAvatarUrl() : null;
    }
    return new PendingMessage(message.getEventId(),
                              message.getTimeStamp(),
                              senderFullName,
                              roomName,
                              spaceRoom,
                              StringUtils.abbreviate(message.getMessageContent(), popupBodyMaxLength),
                              icon);
  }

  /**
   * The page the user lands on when opening the app: their home page, else the
   * default site node — what a bare /portal redirects to. A home that is not
   * an absolute path of this origin (an external link page, a fragment) is
   * replaced by the default site, since the service worker prefixes the url
   * with the origin.
   */
  private String getHomePath(String userName) {
    String home = null;
    try {
      home = portalConfigService.getDefaultPath(userName);
    } catch (Exception e) {
      LOG.warn("Default path of {} unavailable ({}), the chat popup opens the default site instead",
               userName,
               e.getMessage());
    }
    return isPortalPagePath(home) ? home : "/portal/" + portalConfigService.getMetaPortal();
  }

  private static String withQuery(String path, String... parameters) {
    StringBuilder url = new StringBuilder(path);
    char separator = path.contains("?") ? '&' : '?';
    for (int i = 0; i < parameters.length; i += 2) {
      // a Matrix id is not query-safe: an event id of a recent room version
      // carries '+' and '=', which a reader decodes as a space and a separator
      url.append(separator)
         .append(parameters[i])
         .append('=')
         .append(URLEncoder.encode(parameters[i + 1], StandardCharsets.UTF_8));
      separator = '&';
    }
    return url.toString();
  }

  private static boolean isPortalPagePath(String path) {
    return StringUtils.isNotBlank(path)
           && path.startsWith("/")
           && !path.startsWith("//")
           && !path.contains("#")
           // a home carrying its own roomId would win over the one appended
           // below, the chat button reading the first value of the parameter
           && !carriesRoomId(path);
  }

  private static boolean carriesRoomId(String path) {
    int queryIndex = path.indexOf('?');
    if (queryIndex < 0) {
      return false;
    }
    for (String parameter : StringUtils.split(path.substring(queryIndex + 1), '&')) {
      if (StringUtils.equals(parameter, MATRIX_ROOM_ID_PARAM) || parameter.startsWith(MATRIX_ROOM_ID_PARAM + "=")) {
        return true;
      }
    }
    return false;
  }

  private PwaNotificationMessage buildRoomPopup(String userName, String roomId, String subscriptionId, long messageTimestamp) {
    PendingRoomMessages pending = pendingMessages.get(pendingKey(userName, roomId));
    if (pending == null) {
      LOG.debug("Chat popup for {} in {} on device {}: no pending messages, cancelled", userName, roomId, subscriptionId);
      return null;
    }
    // the room can be gone, or its membership end, between the push and the
    // fire: no popup is shown for it, and its buffered messages are dropped
    Room room = matrixService.getById(roomId);
    if (room == null || (room.getSpaceId() != null && !isRoomMember(userName, room))) {
      LOG.debug("Chat popup for {} in {} on device {}: room is gone or recipient is no longer a member of its space, cancelled",
                userName,
                roomId,
                subscriptionId);
      pendingMessages.remove(pendingKey(userName, roomId));
      return null;
    }
    // the durable read watermark is the fire-time guard's authoritative input
    // (a read recorded on another node or before a restart is seen here)
    long readWatermark = getReadWatermark(userName, roomId);
    if (readWatermark > 0) {
      pending.removeUpTo(readWatermark);
      if (pending.isEmpty()) {
        pendingMessages.computeIfPresent(pendingKey(userName, roomId), (key, buffer) -> buffer.isEmpty() ? null : buffer);
      }
    }
    PendingRoomMessages.Snapshot snapshot = pending.coverIfNotifiable(subscriptionId, messageTimestamp);
    if (snapshot == null) {
      LOG.debug("Chat popup for {} in {} on device {}: read or already covered, cancelled", userName, roomId, subscriptionId);
      // read meanwhile, or already covered by this device's room popup of a
      // newer fire (coverage is per device: each subscribed device pops once)
      return null;
    }
    PendingMessage latest = snapshot.latest();
    try {
      LocaleConfig localeConfig = pwaNotificationService.getLocaleConfig(userName);
      Locale locale = localeConfig.getLocale();
      String title = latest.spaceRoom() ? latest.senderFullName() + " " + formatLabel(IN_KEY, locale, "")
          + " " + latest.roomName() : formatLabel(SENDS_YOU_A_CHAT_KEY, locale, latest.senderFullName());
      String body = latest.body();
      if (snapshot.moreCount() > 0) {
        body += "\n" + formatLabel(MORE_MESSAGES_KEY, locale, String.valueOf(snapshot.moreCount()));
      }
      PwaNotificationMessage popup = new PwaNotificationMessage();
      popup.setTitle(title);
      popup.setBody(body);
      popup.setIcon(latest.icon());
      String home = getHomePath(userName);
      // with no app page open, the click only opens the app on the user's
      // landing page: the room stays closed. {@code message} carries the
      // notified event for a future scroll-to-message; no client reads it yet
      popup.setUrl(withQuery(home, MATRIX_MESSAGE_PARAM, latest.eventId()));
      // one popup per room; the tag is also the object the "mark as read" action
      // token is scoped to (pwa hands it back as the trusted room id)
      popup.setTag(roomId);
      popup.setRenotify(true);
      popup.setLang(locale.toLanguageTag());
      // quick action: shown where the OS supports notification actions
      popup.setActions(List.of(new PwaNotificationAction(formatLabel(MARK_READ_LABEL_KEY, locale, ""), MARK_READ_ACTION)));
      popup.setData(Map.of(MATRIX_ROOM_ID_PARAM, roomId,
                           "eventId", latest.eventId(),
                           "ts", String.valueOf(latest.timestamp()),
                           // click: open the room in the page already open
                           PwaNotificationService.DIRECT_CLIENT_ACTION_DATA, OPEN_ROOM_CLIENT_ACTION,
                           // an app page that cannot open the room in place is
                           // navigated to it instead — a page kept in the
                           // background is often frozen and answers nothing
                           PwaNotificationService.DIRECT_CLIENT_ACTION_URL_DATA,
                           withQuery(home, MATRIX_ROOM_ID_PARAM, roomId, MATRIX_MESSAGE_PARAM, latest.eventId())));
      return popup;
    } catch (Exception e) {
      // a failed build must not consume the device's popup: re-arm and rethrow
      pending.reopenCover(subscriptionId, latest.timestamp());
      throw e;
    }
  }

  private void reopenRoomPopup(String userName, String roomId, String subscriptionId, PwaNotificationMessage popup) {
    PendingRoomMessages pending = pendingMessages.get(pendingKey(userName, roomId));
    if (pending == null || popup == null || popup.getData() == null) {
      return;
    }
    String coveredTimestamp = popup.getData().get("ts");
    if (coveredTimestamp != null) {
      // the push never reached the device's push service: make the batch
      // notifiable again for that device unless a newer fire covered further
      pending.reopenCover(subscriptionId, Long.parseLong(coveredTimestamp));
    }
  }

  private String formatLabel(String key, Locale locale, String param) {
    String pattern = resourceBundleService.getSharedString(key, locale);
    if (StringUtils.isBlank(pattern) || StringUtils.equals(pattern, key)) {
      pattern = DEFAULT_LABELS.get(key);
    }
    return pattern.replace("{0}", param);
  }

  private record PendingMessage(String eventId,
                                long timestamp,
                                String senderFullName,
                                String roomName,
                                boolean spaceRoom,
                                String body,
                                String icon) {
  }

  private static final class PendingRoomMessages {

    private final NavigableMap<PendingKey, PendingMessage> messages         = new TreeMap<>();

    /**
     * Per-device "popped up to" watermark: each subscribed device shows the
     * room popup once per message batch, whatever the other devices did.
     */
    private final Map<String, Long>                  coveredBySubscription  = new HashMap<>();

    synchronized void add(PendingMessage message) {
      messages.put(new PendingKey(message.timestamp(), message.eventId()), message);
      while (messages.size() > MAX_PENDING_PER_ROOM) {
        messages.pollFirstEntry();
      }
    }

    synchronized void removeUpTo(long timestamp) {
      messages.headMap(PendingKey.upperBound(timestamp), true).clear();
    }

    synchronized boolean isEmpty() {
      return messages.isEmpty();
    }

    synchronized boolean isStaleAt(long timestamp) {
      Map.Entry<PendingKey, PendingMessage> last = messages.lastEntry();
      return last == null || last.getKey().timestamp() < timestamp;
    }

    synchronized Snapshot coverIfNotifiable(String subscriptionId, long timestamp) {
      long covered = coveredBySubscription.getOrDefault(subscriptionId, 0l);
      if (timestamp <= covered || messages.subMap(PendingKey.lowerBound(timestamp),
                                                  true,
                                                  PendingKey.upperBound(timestamp),
                                                  true).isEmpty()) {
        return null;
      }
      Map.Entry<PendingKey, PendingMessage> last = messages.lastEntry();
      coveredBySubscription.put(subscriptionId, last.getKey().timestamp());
      return new Snapshot(last.getValue(), messages.size() - 1);
    }

    synchronized void reopenCover(String subscriptionId, long expectedCovered) {
      Long covered = coveredBySubscription.get(subscriptionId);
      if (covered != null && covered == expectedCovered) {
        coveredBySubscription.remove(subscriptionId);
      }
    }

    record Snapshot(PendingMessage latest, int moreCount) {
    }

    /**
     * Messages are ordered by the server timestamp they are read up to, and
     * the event id separates two of the same millisecond — keyed on the
     * timestamp alone they would overwrite each other and one would vanish
     * from the "and N more" count.
     */
    private record PendingKey(long timestamp, String eventId) implements Comparable<PendingKey> {

      static PendingKey lowerBound(long timestamp) {
        return new PendingKey(timestamp, "");
      }

      static PendingKey upperBound(long timestamp) {
        return new PendingKey(timestamp, "\uffff");
      }

      @Override
      public int compareTo(PendingKey other) {
        int byTimestamp = Long.compare(timestamp, other.timestamp);
        return byTimestamp == 0 ? StringUtils.compare(eventId, other.eventId) : byTimestamp;
      }
    }
  }

  /**
   * Drops the room buffers whose newest message can no longer fire. Runs at
   * most hourly, on the reception path, so a node that receives nothing keeps
   * nothing to sweep. Each removal goes through {@code computeIfPresent} so it
   * cannot race with a message being buffered for the same room.
   */
  private void sweepStalePendingMessages() {
    long now = System.currentTimeMillis();
    long last = lastPendingSweep.get();
    if (now - last < PENDING_SWEEP_INTERVAL_MS || !lastPendingSweep.compareAndSet(last, now)) {
      return;
    }
    long cutoff = now - PENDING_RETENTION_MS;
    pendingMessages.keySet()
                   .forEach(key -> pendingMessages.computeIfPresent(key,
                                                                    (k, buffer) -> buffer.isStaleAt(cutoff) ? null : buffer));
  }

  private boolean isMentioned(MatrixMessage message, String userName) {
    return isUserIncludedInMentions(message, getReceiverMatrixId(userName));
  }

  /**
   * Returns the full Matrix id of a recipient from its profile, its login when
   * the profile names none.
   *
   * @param userName the recipient's login
   * @return the recipient's full Matrix id, or its login
   */
  private String getReceiverMatrixId(String userName) {
    Identity receiverIdentity = identityManager.getOrCreateUserIdentity(userName);
    if (receiverIdentity != null
        && StringUtils.isNotBlank((String) receiverIdentity.getProfile().getProperties().get(USER_MATRIX_ID))) {
      return matrixService.getUserFullMatrixID((String) receiverIdentity.getProfile().getProperties().get(USER_MATRIX_ID));
    }
    return userName;
  }

  /**
   * Creates the standard mention notification (on-site and mail channels; its
   * push delivery is opted out so the popup stays the room's deferred one).
   */
  private boolean sendMentionNotification(MatrixMessage message, Room room, String userName, String senderUserName) {
    Identity senderIdentity = identityManager.getOrCreateUserIdentity(senderUserName);
    String senderFullName = senderIdentity != null ? senderIdentity.getProfile().getFullName() : "";
    String roomName;
    String roomAvatarUrl = "";
    if (room.getSpaceId() != null) {
      Space space = spaceService.getSpaceById(room.getSpaceId());
      roomName = space.getDisplayName();
      roomAvatarUrl = space.getAvatarUrl();
    } else if (senderIdentity != null) {
      roomName = senderIdentity.getProfile().getFullName();
      roomAvatarUrl = senderIdentity.getProfile().getAvatarUrl();
    } else {
      roomName = message.getSender();
    }

    NotificationContext ctx = NotificationContextImpl.cloneInstance();
    ctx.append(MATRIX_ROOM_ID, message.getRoomId());
    ctx.append(MATRIX_MESSAGE_SENDER, senderUserName);
    ctx.append(MATRIX_ROOM_NAME, roomName);
    ctx.append(MATRIX_ROOM_TYPE, room.getSpaceId() != null ? "SPACE" : "ONE_TO_ONE");
    ctx.append(MATRIX_ROOM_AVATAR, roomAvatarUrl);
    ctx.append(MATRIX_MESSAGE_CONTENT, message.getMessageContent());
    ctx.append(MATRIX_ROOM_MEMBER, userName);
    ctx.append(MATRIX_MESSAGE_SENDER_FULLNAME, senderFullName);
    String permalink = getMessageLink(message);
    ctx.append(MATRIX_MESSAGE_URL, StringUtils.isNotBlank(permalink) ? permalink : "");
    return ctx.getNotificationExecutor()
              .with(ctx.makeCommand(PluginKey.key(MATRIX_MENTION_RECEIVED_NOTIFICATION_PLUGIN)))
              .execute(ctx);
  }

  private String getMessageLink(MatrixMessage message) {
    String urlFormat = "%s?roomId=%s&message=%s";
    Room room = matrixService.getById(message.getRoomId());
    String link = "";
    try {
      if (room.getSpaceId() != null) {
        link = permanentLinkService.getLink(new PermanentLinkObject(SpacePermanentLinkPlugin.OBJECT_TYPE, String.valueOf(room.getSpaceId())));
        return urlFormat.formatted(link, room.getRoomId(), message.getEventId());
      } else {
        String sender;
        sender = matrixService.findUserByMatrixId(message.getSender());
        link = String.format("/portal/%s/profile/%s", this.portalConfigService.getMetaPortal(), sender);
      }
    } catch (Exception e) {
      link = String.format("/portal/%s", portalConfigService.getMetaPortal());
    }
      return urlFormat.formatted(link, room.getRoomId(), message.getEventId());
  }
  
  private boolean isUserIncludedInMentions(MatrixMessage message, String matrixReceiverId) {
      if (message.getMentionedUsers() == null || message.getMentionedUsers().isEmpty()) {
        return false;
      }

      for (String mentionedUser : message.getMentionedUsers()) {
        // In case the username is the user email
        String mentionedMatrixId = "@" + mentionedUser.substring(1).replace("@", "-");
        if (mentionedMatrixId.equals(matrixReceiverId)) {
          return true;
        }
      }
      return false;
    }

  public boolean isPrivateRoomMutedForUser(String userName, String roomId) {
    return getMutedRooms(userName).contains(roomId);
  }

  public void toggleMutePrivateRoom(String userName, String roomId) {
    Set<String> mutedRoomIds = new HashSet<>(getMutedRooms(userName));
    boolean changed;
    changed = mutedRoomIds.remove(roomId);
    if (!changed) {
      changed = mutedRoomIds.add(roomId);
    }
    if (changed) {
      settingService.set(Context.USER.id(userName),
                         USER_CHAT_NOTIFICATION_SCOPE,
                         MUTED_ROOMS,
                         SettingValue.create(JsonUtils.toJsonString(mutedRoomIds)));
    }
  }

  private Set<String> getMutedRooms(String userName) {
    try {
      SettingValue<?> settingValue = settingService.get(Context.USER.id(userName), USER_CHAT_NOTIFICATION_SCOPE, MUTED_ROOMS);
      if (settingValue == null || settingValue.getValue() == null) {
        return Collections.emptySet();
      }
      return JsonUtils.OBJECT_MAPPER.readValue(settingValue.getValue().toString(), new TypeReference<>() {
      });
    } catch (Exception e) {
      LOG.error("Error reading muted rooms setting value for user {}", userName, e);
      return Collections.emptySet();
    }
  }

  private boolean canSendPushNotificationToUser(String userName, Room room) {
    if (room == null) {
      return false;
    }
    boolean roomMuted;
    if (room.getSpaceId() != null) {
      UserSetting userSetting = getUserSettingService().get(userName);
      roomMuted = userSetting != null && userSetting.isSpaceMuted(room.getSpaceId());
    } else {
      roomMuted = isPrivateRoomMutedForUser(userName, room.getRoomId());
    }
    UserStateModel userStatus = getUserStateService().getUserState(userName);
    return !userStatus.getStatus().equals(USER_STATUS_DO_NOT_DISTURB) && !roomMuted;
  }

  private static UserStateService getUserStateService() {
    if (userStateService == null) {
      userStateService = CommonsUtils.getService(UserStateService.class);
    }
    return userStateService;
  }

  private static UserSettingService getUserSettingService() {
    if (userSettingService == null) {
      userSettingService = CommonsUtils.getService(UserSettingService.class);
    }
    return userSettingService;
  }
}
