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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package io.meeds.chat.mcp;

import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.exoplatform.commons.exception.ObjectNotFoundException;
import org.exoplatform.services.log.ExoLogger;
import org.exoplatform.services.log.Log;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import io.meeds.chat.model.ChatConversation;
import io.meeds.chat.model.ChatMessage;
import io.meeds.chat.model.ChatSearchResult;
import io.meeds.chat.model.ChatUnread;
import io.meeds.chat.service.MatrixService;
import io.meeds.mcp.server.plugin.McpToolPlugin;

/**
 * MCP tools exposing the Matrix chat to AI agents. Discovered by the platform
 * mcp-server: a plain {@code @Service} implementing {@link McpToolPlugin} (no
 * {@code @McpTool} annotation, no custom constructor) whose public methods become
 * tools. Each method must have a matching entry, by snake_case name, in
 * {@code ai-tool-definitions.json} or it is silently ignored by the mcp-server.
 */
@Service
public class ChatMcpTool implements McpToolPlugin {

  private static final Log LOG = ExoLogger.getLogger(ChatMcpTool.class);

  @Autowired
  protected MatrixService matrixService;

  /**
   * Lists the chat conversations (direct messages and space rooms) the current
   * user participates in, optionally of one type and matching a text. Tool name:
   * {@code list_chat_conversations}.
   *
   * @param type {@code "dm"} or {@code "space"} to list one type only; both when
   *          omitted
   * @param query a text the conversation title, or a direct message's other
   *          participant username, contains; every conversation when omitted
   * @param limit the maximum number of conversations to return; no maximum when
   *          omitted
   * @param spaceId the id of a space to list only its chat room, never a
   *          direct message; every conversation when omitted. In a run
   *          limited to a space, the MCP server fills it with that space
   *          (its {@code space_scope}), so a digital worker finds its space's
   *          room with no room id given (EXO-96623)
   * @return the current user's matching conversations
   */
  public List<ChatConversation> listChatConversations(String type, String query, Integer limit, Long spaceId) {
    return matrixService.getUserConversations(getCurrentUserName(), type, query, limit, spaceId);
  }

  /**
   * Returns the most recent messages of one of the current user's conversations,
   * in chronological order. Tool name: {@code get_chat_messages}.
   *
   * @param conversationId the Matrix room id, as returned by
   *          {@code list_chat_conversations}
   * @param limit the maximum number of messages to return; defaults to 50 when
   *          omitted by the agent
   * @return the conversation messages, oldest first
   */
  public List<ChatMessage> getChatMessages(String conversationId, Integer limit) {
    return matrixService.getRoomMessages(getCurrentUserName(), conversationId, limit == null ? 50 : limit);
  }

  /**
   * Returns the current user's unread conversations together with their recent
   * messages, to help build a "catch me up" digest of what the user missed. Tool
   * name: {@code get_unread_chat_messages}.
   *
   * @return the current user's unread conversations
   */
  public List<ChatUnread> getUnreadChatMessages() {
    return matrixService.getUnreadConversations(getCurrentUserName());
  }

  /**
   * Sends a text message to one of the current user's conversations, on the user's
   * behalf. Tool name: {@code send_chat_message}.
   *
   * @param conversationId the Matrix room id, as returned by
   *          {@code list_chat_conversations}
   * @param text the plain text message to send
   * @return the created event id, or {@code null} when the message could not be sent
   */
  public String sendChatMessage(String conversationId, String text) {
    String eventId = matrixService.sendMessage(getCurrentUserName(), conversationId, text);
    if (eventId == null) {
      // Never report success on failure: the agent must not pretend the message was sent.
      return "ERROR: the message was NOT sent. The conversation may not exist, you may not have "
          + "access to it, or the chat service is unavailable. Do not tell the user it was sent.";
    }
    return "The message was sent successfully (event id: " + eventId + ").";
  }

  /**
   * Sends a text message to a user, on the current user's behalf, in their
   * direct message, which is opened first when they have none. Tool name:
   * {@code send_direct_message}.
   *
   * @param username the username of the recipient
   * @param text the plain text message to send
   * @return the outcome, worded for the agent: the event id when the message was
   *         sent, why it was not otherwise; the reason of a refusal is the
   *         service's, written for the agent
   */
  public String sendDirectMessage(String username, String text) {
    try {
      String eventId = matrixService.sendDirectMessage(getCurrentUserName(), username, text);
      if (eventId != null) {
        return "The message was sent successfully (event id: " + eventId + ").";
      }
    } catch (ObjectNotFoundException e) {
      return "ERROR: the message was NOT sent. No user has the username '" + username
          + "': find the user's username first. Do not tell the user it was sent.";
    } catch (IllegalAccessException e) {
      return "ERROR: the message was NOT sent. The current user cannot send a direct message to '" + username + "': "
          + e.getMessage() + ". Do not tell the user it was sent.";
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      LOG.warn("Sending a direct message to {} was interrupted", username, e);
    } catch (IllegalArgumentException e) {
      if (StringUtils.startsWith(e.getMessage(), "chat.directMessage.")) {
        return "ERROR: the message was NOT sent. A recipient username other than the current user's is required. "
            + "Do not tell the user it was sent.";
      }
      LOG.warn("Could not send a direct message to {}", username, e);
    } catch (Exception e) {
      LOG.warn("Could not send a direct message to {}", username, e);
    }
    return "ERROR: the message was NOT sent. The text may be empty, or the chat service is unavailable. "
        + "Do not tell the user it was sent.";
  }

  /**
   * Full-text searches the current user's chat messages, either across all their
   * conversations or scoped to a single one. Tool name: {@code search_chat_messages}.
   *
   * @param query the free-text search term
   * @param conversationId an optional Matrix room id (as returned by
   *          {@code list_chat_conversations}) to restrict the search to a single
   *          conversation; when omitted, all the user's conversations are searched
   * @return the matching messages, most recent first, each with its conversation
   */
  public List<ChatSearchResult> searchChatMessages(String query, String conversationId) {
    return matrixService.searchChatMessages(getCurrentUserName(), query, conversationId, 20);
  }

}
