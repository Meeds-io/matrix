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
package io.meeds.chat.service.utils;

import java.io.IOException;

import org.exoplatform.ws.frameworks.json.impl.JsonException;

/**
 * A sign-in to the chat server with the JWT of a user, which {@code MatrixService}
 * runs when it holds no access token for that user.
 */
@FunctionalInterface
public interface MatrixSignIn {

  /**
   * Signs the user in.
   *
   * @param jwtToken the JWT of the user
   * @return the access token of the user's chat account
   * @throws JsonException when the answer can't be read
   * @throws IOException when a request fails or times out
   * @throws InterruptedException when a request or a wait is interrupted
   */
  String getAccessToken(String jwtToken) throws JsonException, IOException, InterruptedException;
}
