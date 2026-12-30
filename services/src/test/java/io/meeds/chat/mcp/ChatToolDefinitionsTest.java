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
 * conversations names no room, so the space scope refuses it); the listing
 * answers the space's own room, its space argument filled with the run's space
 * (EXO-96623); nothing lists the user's other conversations. A direct
 * message goes only to a member of the run's space, the username tied to the
 * space by the space_member resolver (EXO-97175).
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

    JSONObject list = tools.get("list_chat_conversations").getJSONObject("space_scope");
    assertEquals("space_id", list.getString("space_arg"));
    assertEquals("use_scope", list.getString("when_absent"));
    assertEquals("[\"type\",\"query\",\"limit\"]", list.getJSONArray("allowed_args").toString());
    assertFalse(list.has("object_arg"));
    assertFalse(list.has("space_admin"));
    assertEquals("integer",
                 tools.get("list_chat_conversations")
                      .getJSONObject("input_schema")
                      .getJSONObject("properties")
                      .getJSONObject("space_id")
                      .getString("type"));

    assertTrue(tools.get("send_direct_message").getBoolean("require_approval"));
    assertEquals("[\"username\",\"text\"]",
                 tools.get("send_direct_message").getJSONObject("input_schema").getJSONArray("required").toString());

    assertFalse(tools.get("get_unread_chat_messages").has("space_scope"));

    JSONObject direct = tools.get("send_direct_message").getJSONObject("space_scope");
    assertEquals("username", direct.getString("object_arg"));
    assertEquals("space_member", direct.getString("resolver"));
    assertEquals("username", direct.getString("id_format"));
    assertEquals("[\"text\"]", direct.getJSONArray("allowed_args").toString());
    assertEquals("member", direct.getString("space_role"));
    assertFalse(direct.has("space_arg"));
    assertFalse(direct.has("space_admin"));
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
    assertEquals(Map.of("send_chat_message", "member", "send_direct_message", "member"), roles);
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
   * The shipped listing declaration, run through the server's check under a
   * space scope (EXO-96623): with no argument, or with only a type, a query or
   * a limit, the call gets the run's space as {@code space_id}, so it lists
   * that space's room; the run's own space passes as sent; another space, or
   * an argument the declaration doesn't accept, is refused.
   * Mutant: {@code when_absent} dropped.
   */
  @Test
  @SuppressWarnings("unchecked")
  void listingIsLimitedToTheRunsSpace() {
    ObjectProvider<SpaceScopeResolver> provider = mock(ObjectProvider.class);
    when(provider.orderedStream()).thenAnswer(invocation -> Stream.empty());
    McpToolSpaceScopeService service = new McpToolSpaceScopeService(provider);
    ActingIdentity run = ActingIdentity.agent("support-desk", "SUPPORT_DESK", Origin.MENTION, 12L);
    SimpleToolDefinition list = McpToolUtils.parseToolDefinitions(getClass().getResource("/ai-tool-definitions.json"))
                                            .stream()
                                            .collect(Collectors.toMap(SimpleToolDefinition::getName, tool -> tool))
                                            .get("list_chat_conversations");

    assertEquals(12L, new JSONObject(service.enforce("list_chat_conversations", list, "{}", run)).getLong("space_id"));
    JSONObject filtered = new JSONObject(service.enforce("list_chat_conversations",
                                                         list,
                                                         "{\"type\":\"space\",\"query\":\"zephyr\",\"limit\":3}",
                                                         run));
    assertEquals(12L, filtered.getLong("space_id"));
    assertEquals("zephyr", filtered.getString("query"));
    String inSpace = "{\"space_id\":12}";
    assertEquals(12L, new JSONObject(service.enforce("list_chat_conversations", list, inSpace, run)).getLong("space_id"));
    for (String refused : new String[] { "{\"space_id\":13}", "{\"conversation_id\":\"!space:matrix.test\"}",
        "{\"space_id\":12,\"user_name\":\"john\"}" }) {
      assertThrows(SpaceScopeRefusedException.class,
                   () -> service.enforce("list_chat_conversations", list, refused, run),
                   refused);
    }
  }

  /**
   * The new texts reach an upgraded instance on a plain restart: the add-on
   * lists the digest of each text it shipped before (jq -jcS '{description,
   * input_schema}' | shasum -a 256: the search's before EXO-96257 and before
   * EXO-96623, the listing's before EXO-91899 and before EXO-96623), and a
   * current text replaces nothing. The search tells a run limited to a space
   * where its room id comes from, the listing that it answers that space's
   * room.
   *
   * @throws Exception when a file can't be read
   */
  @Test
  void changedTextsReplaceTheTextsTheyShippedBefore() throws Exception {
    JSONObject upgrades;
    try (InputStream file = getClass().getResourceAsStream("/ai-tool-definition-upgrades.json")) {
      upgrades = new JSONObject(new String(file.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8));
    }
    Map<String, JSONArray> replaced = new HashMap<>();
    JSONArray tools = upgrades.getJSONArray("tools");
    for (int i = 0; i < tools.length(); i++) {
      replaced.put(tools.getJSONObject(i).getString("name"), tools.getJSONObject(i).getJSONArray("replaced_definitions"));
    }
    assertEquals(Map.of("search_chat_messages",
                        java.util.List.of("1a7b4eed9d7114a023ba3a9edc19a099316f9c4796e5cae9f8fa543b6742f49a",
                                          "3c093396c4d35e0129d788a81b2cbc9da42f3659df7432ecbd51c7cda2c438e3"),
                        "list_chat_conversations",
                        java.util.List.of("3ae47f11c3a0085ee04c518598566cfb1b8233fb8d73147912f2c40ee41ca9cd",
                                          "bccf6462fd7a0453ad89ca798e814ec1ccd41c5bd3314be70b3069097b289c3a")),
                 replaced.entrySet()
                         .stream()
                         .collect(Collectors.toMap(Map.Entry::getKey,
                                                   entry -> entry.getValue().toList().stream().map(String::valueOf).toList())));
    Map<String, SimpleToolDefinition> shipped = McpToolUtils.parseToolDefinitions(getClass().getResource("/ai-tool-definitions.json"))
                                                            .stream()
                                                            .collect(Collectors.toMap(SimpleToolDefinition::getName, tool -> tool));
    for (Map.Entry<String, JSONArray> entry : replaced.entrySet()) {
      SimpleToolDefinition tool = shipped.get(entry.getKey());
      assertFalse(entry.getValue().toList().contains(McpToolUtils.definitionDigest(tool.getDescription(), tool.getInputSchema())),
                  entry.getKey());
    }
    assertTrue(shipped.get("search_chat_messages")
                      .getDescription()
                      .contains("pass that space's chat room id as conversation_id, which list_chat_conversations returns for the space"));
    assertTrue(shipped.get("list_chat_conversations")
                      .getDescription()
                      .contains("in a run limited to a space, this call with no argument returns that space's chat room"));
  }

  /**
   * The user may correct the message of the two sending tools on the approval
   * card, and nothing else of them (EXO-98632).
   *
   * @throws Exception never
   */
  @Test
  void onlyTheMessageCanBeEditedOnTheCard() throws Exception {
    try (InputStream definitions = getClass().getResourceAsStream("/ai-tool-definitions.json")) {
      JSONArray array = new JSONObject(new String(definitions.readAllBytes())).getJSONArray("tools");
      Map<String, String> texts = new HashMap<>();
      for (int i = 0; i < array.length(); i++) {
        if (array.getJSONObject(i).has("text_arguments")) {
          texts.put(array.getJSONObject(i).getString("name"), array.getJSONObject(i).getJSONObject("text_arguments").toString());
        }
      }
      assertEquals(Map.of("send_chat_message", "{\"text\":\"plain\"}", "send_direct_message", "{\"text\":\"plain\"}"), texts);
    }
  }
}
