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

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.lang3.StringUtils;
import org.exoplatform.services.user.UserStateService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.annotation.Secured;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

@RestController
@RequestMapping("/presences")
@Tag(name = "/presences", description = "Reads the presence of users")
public class PresenceRest {

  /**
   * How many distinct user names one request may ask at most: the page sends no
   * more in one request (PRESENCE_MAX_NAMES in MatrixService.js)
   */
  private static final int MAX_USER_NAMES = 100;

  @Autowired
  private UserStateService userStateService;

  @GetMapping(produces = MediaType.APPLICATION_JSON_VALUE)
  @Secured("users")
  @Operation(summary = "Get the presence of users", method = "GET",
             description = "Get the presence status of each asked user, by user name. A user who is invisible is answered as offline")
  @ApiResponses(value = { @ApiResponse(responseCode = "200", description = "Request fulfilled"),
      @ApiResponse(responseCode = "400", description = "Too many user names"),
      @ApiResponse(responseCode = "403", description = "Unauthorized operation"),
      @ApiResponse(responseCode = "500", description = "Internal server error") })
  public ResponseEntity<Map<String, String>> getPresences(@Parameter(description = "Names of the users", required = true)
                                                          @RequestParam("userNames")
                                                          List<String> userNames) {
    List<String> askedUserNames = userNames.stream()
                                           .filter(StringUtils::isNotBlank)
                                           .distinct()
                                           .toList();
    if (askedUserNames.size() > MAX_USER_NAMES) {
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "presences.tooManyUserNames");
    }
    Map<String, String> presences = new HashMap<>();
    askedUserNames.forEach(userName -> presences.put(userName, getPresence(userName)));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(presences);
  }

  private String getPresence(String userName) {
    String status = userStateService.getUserState(userName).getStatus();
    return UserStateService.INVISIBLE.equals(status) ? UserStateService.STATUS_OFFLINE : status;
  }

}
