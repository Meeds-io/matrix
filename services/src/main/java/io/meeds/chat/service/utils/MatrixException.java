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
package io.meeds.chat.service.utils;

/**
 * Raised when a Matrix client-server API call fails with an unexpected HTTP
 * status (i.e. not a handled 401/403/404). Carries the server-provided error
 * details for troubleshooting.
 */
public class MatrixException extends RuntimeException {

  /** The HTTP status the server answered, 0 when unknown. */
  private final int statusCode;

  /**
   * @param message what failed
   */
  public MatrixException(String message) {
    this(message, 0);
  }

  /**
   * @param message what failed
   * @param statusCode the HTTP status the server answered, 0 when unknown
   */
  public MatrixException(String message, int statusCode) {
    super(message);
    this.statusCode = statusCode;
  }

  /**
   * @return the HTTP status the server answered, 0 when unknown
   */
  public int getStatusCode() {
    return statusCode;
  }

  /**
   * @return true when the server was unavailable or limited the rate (a 5xx
   *         or a 429): the same call may pass a little later
   */
  public boolean isTransient() {
    return statusCode == 429 || statusCode >= 500;
  }

}
