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
package io.meeds.chat.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.services.user.UserStateModel;
import org.exoplatform.services.user.UserStateService;

@ExtendWith(MockitoExtension.class)
class PresenceServiceTest {

  @Mock
  private UserStateService userStateService;

  @InjectMocks
  private PresenceService  presenceService;

  @Test
  void readsEachDistinctNameOnceAndIgnoresBlankOnes() {
    // the answer for a name no user has, as for any user who is not connected
    when(userStateService.getUserState(anyString())).thenReturn(presence("ghost", UserStateService.STATUS_OFFLINE));
    when(userStateService.getUserState("john")).thenReturn(presence("john", UserStateService.DEFAULT_STATUS));
    when(userStateService.getUserState("james")).thenReturn(presence("james", "donotdisturb"));

    assertEquals(Map.of("john", "available", "james", "donotdisturb", "ghost", "offline"),
                 presenceService.getPresences(Arrays.asList("john", "james", "john", " ", "", null, "ghost")));
    verify(userStateService, times(1)).getUserState("john");
    verify(userStateService, times(3)).getUserState(anyString());
  }

  @Test
  void answersAnInvisibleUserAsOffline() {
    when(userStateService.getUserState("john")).thenReturn(presence("john", UserStateService.INVISIBLE));

    assertEquals(Map.of("john", "offline"), presenceService.getPresences(List.of("john")));
  }

  @Test
  void refusesMoreThanOneHundredDistinctNames() {
    List<String> userNames = new ArrayList<>(IntStream.rangeClosed(1, 101).mapToObj(index -> "user" + index).toList());

    IllegalArgumentException refusal = assertThrows(IllegalArgumentException.class,
                                                    () -> presenceService.getPresences(userNames));
    assertEquals("presences.tooManyUserNames", refusal.getMessage());
    verifyNoInteractions(userStateService);

    // a name asked twice counts once
    when(userStateService.getUserState(anyString())).thenReturn(presence("ghost", UserStateService.STATUS_OFFLINE));
    userNames.set(100, "user1");
    assertEquals(100, presenceService.getPresences(userNames).size());
  }

  private static UserStateModel presence(String userName, String status) {
    return new UserStateModel(userName, 0, status);
  }

}
