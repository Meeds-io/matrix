/*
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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package io.meeds.chat.mcp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import io.meeds.mcp.server.constant.Origin;
import io.meeds.mcp.server.model.ActingIdentity;
import io.meeds.mcp.server.model.SimpleToolDefinition;
import io.meeds.mcp.server.model.SpaceScopeRefusedException;
import io.meeds.mcp.server.plugin.SpaceScopeResolver;
import io.meeds.mcp.server.service.McpToolSpaceScopeService;
import io.meeds.mcp.server.util.McpToolUtils;

/**
 * The chat tools' space scope: in a run limited to a space, a room can be
 * read and written to through its id, which the chat_room resolver ties to
 * the space, and searched in through that id (a search across all the user's
 * conversations names no room, so the space scope refuses it); nothing lists
 * the user's conversations, or messages a user by username.
 */
class ChatToolDefinitionsTest {

  @Test
  void roomReadSearchAndWriteDeclareTheirSpaceScopeAndNothingElseDoes() throws Exception {
    Map<String, JSONObject> tools = new HashMap<>();
    try (InputStream definitions = getClass().getResourceAsStream("/ai-tool-definitions.json")) {
      JSONArray array = new JSONObject(new String(definitions.readAllBytes())).getJSONArray("tools");
      for (int i = 0; i < array.length(); i++) {
        tools.put(array.getJSONObject(i).getString("name"), array.getJSONObject(i));
      }
    }

    JSONObject read = tools.get("get_chat_messages").getJSONObject("space_scope");
    assertEquals("conversation_id", read.getString("object_arg"));
    assertEquals(ChatRoomSpaceScopeResolver.NAME, read.getString("resolver"));
    assertEquals("matrix_room", read.getString("id_format"));
    assertEquals("[\"limit\"]", read.getJSONArray("allowed_args").toString());

    JSONObject search = tools.get("search_chat_messages").getJSONObject("space_scope");
    assertEquals("conversation_id", search.getString("object_arg"));
    assertEquals(ChatRoomSpaceScopeResolver.NAME, search.getString("resolver"));
    assertEquals("matrix_room", search.getString("id_format"));
    assertEquals("[\"query\"]", search.getJSONArray("allowed_args").toString());

    JSONObject write = tools.get("send_chat_message").getJSONObject("space_scope");
    assertEquals("conversation_id", write.getString("object_arg"));
    assertEquals(ChatRoomSpaceScopeResolver.NAME, write.getString("resolver"));
    assertEquals("matrix_room", write.getString("id_format"));
    assertEquals("[\"text\"]", write.getJSONArray("allowed_args").toString());
    assertTrue(tools.get("send_chat_message").getBoolean("require_approval"));

    assertTrue(tools.get("send_direct_message").getBoolean("require_approval"));
    assertEquals("[\"username\",\"text\"]",
                 tools.get("send_direct_message").getJSONObject("input_schema").getJSONArray("required").toString());

    for (String unscoped : new String[] { "list_chat_conversations", "get_unread_chat_messages",
        "send_direct_message" }) {
      assertFalse(tools.get(unscoped).has("space_scope"), unscoped);
    }
  }

  /**
   * Each space-scoped write declares in {@code space_role} the role the member
   * who asks a digital worker for it must hold in the call's space
   * (EXO-91405), and no space-scoped read declares one: a member of the room
   * writes in it, so the message is {@code member}.
   * Mutants: the write's role dropped or changed, or the read given one.
   *
   * @throws Exception when the shipped definitions can't be read
   */
  @Test
  void spaceScopedWritesDeclareTheAskersSpaceRole() throws Exception {
    Map<String, String> roles = new HashMap<>();
    try (InputStream definitions = getClass().getResourceAsStream("/ai-tool-definitions.json")) {
      JSONArray array = new JSONObject(new String(definitions.readAllBytes())).getJSONArray("tools");
      for (int i = 0; i < array.length(); i++) {
        JSONObject tool = array.getJSONObject(i);
        JSONObject scope = tool.optJSONObject("space_scope");
        if (scope == null) {
          continue;
        }
        JSONObject annotations = tool.optJSONObject("annotations");
        if (annotations != null && annotations.optBoolean("readOnlyHint")) {
          assertFalse(scope.has("space_role"), tool.getString("name"));
        } else {
          assertTrue(scope.has("space_role"), tool.getString("name"));
          roles.put(tool.getString("name"), scope.getString("space_role"));
        }
      }
    }
    assertEquals(Map.of("send_chat_message", "member"), roles);
  }

  /**
   * The shipped search declaration, run through the server's check under a
   * space scope with the room resolver answering: a search in the room of
   * the space passes as sent; one in another space's room, in a direct
   * message, with no room (all the user's conversations), or with an
   * argument the declaration doesn't accept is refused.
   * Mutants: the declaration dropped; another argument accepted.
   */
  @Test
  @SuppressWarnings("unchecked")
  void searchIsEnforcedUnderASpaceScope() {
    SpaceScopeResolver rooms = mock(SpaceScopeResolver.class);
    when(rooms.getName()).thenReturn(ChatRoomSpaceScopeResolver.NAME);
    when(rooms.spaceOf("!space:matrix.test")).thenReturn(12L);
    when(rooms.spaceOf("!other:matrix.test")).thenReturn(13L);
    when(rooms.spaceOf("!direct:matrix.test")).thenReturn(null);
    ObjectProvider<SpaceScopeResolver> provider = mock(ObjectProvider.class);
    when(provider.orderedStream()).thenAnswer(invocation -> Stream.of(rooms));
    McpToolSpaceScopeService service = new McpToolSpaceScopeService(provider);
    ActingIdentity run = ActingIdentity.agent("support-desk", "SUPPORT_DESK", Origin.MENTION, 12L);
    SimpleToolDefinition search = McpToolUtils.parseToolDefinitions(getClass().getResource("/ai-tool-definitions.json"))
                                              .stream()
                                              .collect(Collectors.toMap(SimpleToolDefinition::getName, tool -> tool))
                                              .get("search_chat_messages");

    String inSpace = "{\"query\":\"budget\",\"conversation_id\":\"!space:matrix.test\"}";
    assertSame(inSpace, service.enforce("search_chat_messages", search, inSpace, run));
    for (String refused : new String[] { "{\"query\":\"budget\",\"conversation_id\":\"!other:matrix.test\"}",
        "{\"query\":\"budget\",\"conversation_id\":\"!direct:matrix.test\"}", "{\"query\":\"budget\"}",
        "{\"query\":\"budget\",\"conversation_id\":\"!space:matrix.test\",\"space_id\":12}" }) {
      assertThrows(SpaceScopeRefusedException.class, () -> service.enforce("search_chat_messages", search, refused, run), refused);
    }
  }

  /**
   * The search's new text, which tells a run limited to a space to pass that
   * space's room id, reaches an upgraded instance on a plain restart: the
   * add-on lists the digest of the text it shipped before (jq -jcS
   * '{description, input_schema}' | shasum -a 256, on feature/rtd before
   * EXO-96257), and the current text replaces nothing.
   * Mutants: the digest dropped or changed, the sentence dropped.
   *
   * @throws Exception when a file can't be read
   */
  @Test
  void searchReplacesTheTextItShippedBefore() throws Exception {
    JSONObject upgrades;
    try (InputStream file = getClass().getResourceAsStream("/ai-tool-definition-upgrades.json")) {
      upgrades = new JSONObject(new String(file.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    }
    JSONArray tools = upgrades.getJSONArray("tools");
    assertEquals(1, tools.length());
    assertEquals("search_chat_messages", tools.getJSONObject(0).getString("name"));
    JSONArray replaced = tools.getJSONObject(0).getJSONArray("replaced_definitions");
    assertEquals(1, replaced.length());
    assertEquals("1a7b4eed9d7114a023ba3a9edc19a099316f9c4796e5cae9f8fa543b6742f49a", replaced.getString(0));
    SimpleToolDefinition search = McpToolUtils.parseToolDefinitions(getClass().getResource("/ai-tool-definitions.json"))
                                              .stream()
                                              .filter(tool -> "search_chat_messages".equals(tool.getName()))
                                              .findFirst()
                                              .orElseThrow();
    assertFalse(replaced.getString(0).equals(McpToolUtils.definitionDigest(search.getDescription(), search.getInputSchema())));
    assertTrue(search.getDescription().contains("In a run limited to a space, pass that space's chat room id as conversation_id"));
  }
}
