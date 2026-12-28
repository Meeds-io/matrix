/*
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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package io.meeds.chat.service;

import static io.meeds.chat.service.utils.MatrixConstants.SPACE_CHAT_AUTHORIZED;
import static io.meeds.chat.service.utils.MatrixConstants.SPACE_CHAT_ENABLED_BY_DEFAULT;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import io.meeds.chat.service.model.SpaceTemplateSetting;
import io.meeds.social.space.template.model.SpaceTemplate;

/**
 * The chat settings of a space template in its three cases: no extended
 * property, a map without the chat keys, and the chat keys, one or both. A
 * template's map also holds the space security settings (EXO-93237), which
 * must not turn its chat off.
 */
class MatrixServiceSpaceTemplateSettingTest {

  private static final List<String> AUTHORIZED_LAYOUTS = List.of("project", "circle");

  private static final String       KEEP_INSIDE        = "meeds.documents.keepInsideSpace";

  private static final String       LIMIT_ACCESS       = "meeds.documents.limitAccessManagement";

  @Test
  void templateWithNoExtendedPropertyTakesItsLayoutValue() {
    assertChatSettings(true, true, template("project", null));
    assertChatSettings(false, false, template("community", null));
    assertChatSettings(true, true, template("circle", Map.of()));
  }

  @Test
  void templateHoldingOnlyOtherKeysTakesItsLayoutValue() {
    assertChatSettings(true, true, template("project", Map.of(KEEP_INSIDE, "true", LIMIT_ACCESS, "true")));
    assertChatSettings(false, false, template("community", Map.of(KEEP_INSIDE, "true")));
  }

  @Test
  void templateHoldingTheChatKeysTakesTheirValues() {
    assertChatSettings(false, true, template("project", Map.of(SPACE_CHAT_AUTHORIZED, "false",
                                                               SPACE_CHAT_ENABLED_BY_DEFAULT, "true",
                                                               KEEP_INSIDE, "true")));
    assertChatSettings(true, false, template("community", Map.of(SPACE_CHAT_AUTHORIZED, "true",
                                                                 SPACE_CHAT_ENABLED_BY_DEFAULT, "false")));
  }

  @Test
  void templateHoldingOneChatKeyTakesItsLayoutValueForTheOther() {
    assertChatSettings(false, true, template("project", Map.of(SPACE_CHAT_AUTHORIZED, "false")));
    assertChatSettings(false, true, template("community", Map.of(SPACE_CHAT_AUTHORIZED, "false",
                                                                 SPACE_CHAT_ENABLED_BY_DEFAULT, "true")));
    assertChatSettings(true, false, template("community", Map.of(SPACE_CHAT_AUTHORIZED, "true")));
  }

  @Test
  void settingNamesTheTemplate() {
    SpaceTemplate spaceTemplate = template("project", null);

    SpaceTemplateSetting setting = MatrixService.toSpaceTemplateSetting(spaceTemplate, AUTHORIZED_LAYOUTS);

    assertEquals(spaceTemplate.getId(), setting.getId());
    assertEquals(spaceTemplate.getName(), setting.getName());
    assertEquals(spaceTemplate.getIcon(), setting.getIcon());
  }

  private void assertChatSettings(boolean authorized, boolean enabledByDefault, SpaceTemplate spaceTemplate) {
    SpaceTemplateSetting setting = MatrixService.toSpaceTemplateSetting(spaceTemplate, AUTHORIZED_LAYOUTS);
    String description = spaceTemplate.getLayout() + " " + spaceTemplate.getExtendedProperties();
    if (authorized) {
      assertTrue(setting.isAuthorized(), description);
    } else {
      assertFalse(setting.isAuthorized(), description);
    }
    if (enabledByDefault) {
      assertTrue(setting.isChatEnabledByDefault(), description);
    } else {
      assertFalse(setting.isChatEnabledByDefault(), description);
    }
  }

  private SpaceTemplate template(String layout, Map<String, String> extendedProperties) {
    SpaceTemplate spaceTemplate = new SpaceTemplate();
    spaceTemplate.setId(3l);
    spaceTemplate.setName("Template " + layout);
    spaceTemplate.setIcon("fa-icon");
    spaceTemplate.setLayout(layout);
    spaceTemplate.setExtendedProperties(extendedProperties == null ? null : new HashMap<>(extendedProperties));
    return spaceTemplate;
  }

}
