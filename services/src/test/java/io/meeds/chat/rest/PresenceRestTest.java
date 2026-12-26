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

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Arrays;
import java.util.stream.IntStream;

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

import org.exoplatform.services.user.UserStateModel;
import org.exoplatform.services.user.UserStateService;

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
  private UserStateService      userStateService;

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
    verifyNoInteractions(userStateService);
  }

  @Test
  void readsEachDistinctNameOnceAndIgnoresBlankOnes() throws Exception {
    // the answer for a name no user has, as for any user who is not connected
    when(userStateService.getUserState(anyString())).thenReturn(presence("ghost", UserStateService.STATUS_OFFLINE));
    when(userStateService.getUserState("john")).thenReturn(presence("john", UserStateService.DEFAULT_STATUS));
    when(userStateService.getUserState("james")).thenReturn(presence("james", "donotdisturb"));

    String answer = mockMvc.perform(get(REST_PATH).param(PARAMETER, "john", "james", "john", " ", "", "ghost")
                                                  .with(currentUser()))
                           .andExpect(status().isOk())
                           .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                           .andReturn()
                           .getResponse()
                           .getContentAsString();

    JSONAssert.assertEquals("{\"john\":\"available\",\"james\":\"donotdisturb\",\"ghost\":\"offline\"}", answer, true);
    verify(userStateService, times(1)).getUserState("john");
    verify(userStateService, times(3)).getUserState(anyString());
  }

  @Test
  void answersAnInvisibleUserAsOffline() throws Exception {
    when(userStateService.getUserState("john")).thenReturn(presence("john", UserStateService.INVISIBLE));
    when(userStateService.getUserState(CURRENT_USER)).thenReturn(presence(CURRENT_USER, UserStateService.INVISIBLE));

    String answer = mockMvc.perform(get(REST_PATH).param(PARAMETER, "john", CURRENT_USER).with(currentUser()))
                           .andExpect(status().isOk())
                           .andReturn()
                           .getResponse()
                           .getContentAsString();

    JSONAssert.assertEquals("{\"john\":\"offline\",\"mary\":\"offline\"}", answer, true);
  }

  @Test
  void refusesMoreThanOneHundredDistinctNames() throws Exception {
    when(userStateService.getUserState(anyString())).thenReturn(presence("ghost", UserStateService.STATUS_OFFLINE));
    String[] userNames = IntStream.rangeClosed(1, 101).mapToObj(index -> "user" + index).toArray(String[]::new);

    mockMvc.perform(get(REST_PATH).param(PARAMETER, userNames).with(currentUser()))
           .andExpect(status().isBadRequest())
           .andExpect(status().reason("presences.tooManyUserNames"));
    verifyNoInteractions(userStateService);

    // a name asked twice counts once
    mockMvc.perform(get(REST_PATH).param(PARAMETER, Arrays.copyOf(userNames, 100))
                                  .param(PARAMETER, "user1")
                                  .with(currentUser()))
           .andExpect(status().isOk())
           .andExpect(jsonPath("$.length()").value(100));
  }

  private static UserStateModel presence(String userName, String status) {
    return new UserStateModel(userName, 0, status);
  }

  private static RequestPostProcessor currentUser() {
    return user(CURRENT_USER).authorities(new SimpleGrantedAuthority("users"));
  }

}
