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
package io.meeds.chat.rest;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.skyscreamer.jsonassert.JSONAssert;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureWebMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import io.meeds.chat.service.PresenceService;
import io.meeds.spring.web.security.PortalAuthenticationManager;
import io.meeds.spring.web.security.WebSecurityConfiguration;

import jakarta.servlet.Filter;

@SpringBootTest(classes = { PresenceRest.class, PortalAuthenticationManager.class })
@ContextConfiguration(classes = { WebSecurityConfiguration.class })
@AutoConfigureWebMvc
@AutoConfigureMockMvc(addFilters = false)
class PresenceRestTest {

  private static final String   REST_PATH    = "/presences";

  private static final String   PARAMETER    = "userNames";

  private static final String   CURRENT_USER = "mary";

  private MockMvc               mockMvc;

  @Autowired
  private SecurityFilterChain   filterChain;

  @Autowired
  private WebApplicationContext context;

  @MockitoBean
  private PresenceService       presenceService;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).addFilters(filterChain.getFilters().toArray(new Filter[0])).build();
  }

  @Test
  void requiresASignIn() throws Exception {
    mockMvc.perform(get(REST_PATH).param(PARAMETER, "john"))
           .andExpect(status().isForbidden());
    mockMvc.perform(get(REST_PATH).param(PARAMETER, "john")
                                  .with(user(CURRENT_USER).authorities(new SimpleGrantedAuthority("guests"))))
           .andExpect(status().isForbidden());
    verifyNoInteractions(presenceService);
  }

  @Test
  void answersThePresencesOfTheAskedUsers() throws Exception {
    when(presenceService.getPresences(List.of("john", "james"))).thenReturn(Map.of("john", "available", "james", "offline"));

    String answer = mockMvc.perform(get(REST_PATH).param(PARAMETER, "john", "james").with(currentUser()))
                           .andExpect(status().isOk())
                           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                           .andReturn()
                           .getResponse()
                           .getContentAsString();

    JSONAssert.assertEquals("{\"john\":\"available\",\"james\":\"offline\"}", answer, true);
  }

  @Test
  void answers400WhenTheServiceRefusesTheNames() throws Exception {
    when(presenceService.getPresences(List.of("john"))).thenThrow(new IllegalArgumentException("presences.tooManyUserNames"));

    mockMvc.perform(get(REST_PATH).param(PARAMETER, "john").with(currentUser()))
           .andExpect(status().isBadRequest())
           .andExpect(status().reason("presences.tooManyUserNames"));
  }

  private static RequestPostProcessor currentUser() {
    return user(CURRENT_USER).authorities(new SimpleGrantedAuthority("users"));
  }

}
