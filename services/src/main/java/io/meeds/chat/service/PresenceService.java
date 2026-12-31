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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.exoplatform.services.user.UserStateService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Reads the presence of users.
 */
@Service
public class PresenceService {

  /**
   * How many distinct users can be asked at once at most: the page sends no more
   * in one request (PRESENCE_MAX_NAMES in MatrixService.js)
   */
  public static final int  MAX_USER_NAMES = 100;

  @Autowired
  private UserStateService userStateService;

  /**
   * Reads the presence status of each user. A user who is invisible is answered
   * as offline, which is displayed the same way.
   *
   * @param userNames the names of the users: a name asked twice is read once, a
   *          blank one is ignored
   * @return the presence status by user name
   * @throws IllegalArgumentException when more than {@link #MAX_USER_NAMES}
   *           distinct users are asked: no presence is read
   */
  public Map<String, String> getPresences(List<String> userNames) {
    List<String> askedUserNames = userNames.stream()
                                           .filter(StringUtils::isNotBlank)
                                           .distinct()
                                           .toList();
    if (askedUserNames.size() > MAX_USER_NAMES) {
      throw new IllegalArgumentException("presences.tooManyUserNames");
    }
    Map<String, String> presences = new HashMap<>();
    askedUserNames.forEach(userName -> presences.put(userName, getPresence(userName)));
    return presences;
  }

  private String getPresence(String userName) {
    String status = userStateService.getUserState(userName).getStatus();
    return UserStateService.INVISIBLE.equals(status) ? UserStateService.STATUS_OFFLINE : status;
  }

}
