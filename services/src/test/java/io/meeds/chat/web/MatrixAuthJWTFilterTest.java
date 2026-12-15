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
package io.meeds.chat.web;

import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_JWT_COOKIE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;

import io.meeds.chat.service.MatrixService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.exoplatform.container.ExoContainer;
import org.exoplatform.container.ExoContainerContext;

class MatrixAuthJWTFilterTest {

  private static final String           USER      = "john";

  private static final String           MATRIX_ID = "john-matrix";

  private MockedStatic<ExoContainerContext> contextMock;

  private MatrixService                 matrixService;

  private HttpServletRequest            request;

  private HttpServletResponse           response;

  private FilterChain                   chain;

  private final MatrixAuthJWTFilter     filter    = new MatrixAuthJWTFilter();

  @BeforeEach
  void setUp() {
    matrixService = mock(MatrixService.class);
    when(matrixService.isServiceEnabled()).thenReturn(true);
    when(matrixService.getMatrixIdForUser(USER)).thenReturn(MATRIX_ID);
    when(matrixService.getJWTSessionToken(MATRIX_ID)).thenReturn("fresh-token");
    ExoContainer container = mock(ExoContainer.class);
    when(container.getComponentInstanceOfType(MatrixService.class)).thenReturn(matrixService);
    contextMock = mockStatic(ExoContainerContext.class);
    contextMock.when(ExoContainerContext::getCurrentContainer).thenReturn(container);
    request = mock(HttpServletRequest.class);
    response = mock(HttpServletResponse.class);
    chain = mock(FilterChain.class);
  }

  @AfterEach
  void tearDown() {
    contextMock.close();
  }

  @Test
  void issuesCookieWhenAuthenticatedUserHasNone() throws Exception {
    when(request.getRemoteUser()).thenReturn(USER);
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie("JSESSIONID", "abc") });

    filter.doFilter(request, response, chain);

    ArgumentCaptor<Cookie> cookie = ArgumentCaptor.forClass(Cookie.class);
    verify(response).addCookie(cookie.capture());
    assertEquals(MATRIX_JWT_COOKIE, cookie.getValue().getName());
    assertEquals("fresh-token", cookie.getValue().getValue());
    verify(chain).doFilter(request, response);
  }

  @Test
  void keepsCookieThatIsStillValid() throws Exception {
    when(request.getRemoteUser()).thenReturn(USER);
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie(MATRIX_JWT_COOKIE, "valid-token") });
    when(matrixService.isValidJWTSessionToken("valid-token")).thenReturn(true);

    filter.doFilter(request, response, chain);

    verify(response, never()).addCookie(any());
    verify(chain).doFilter(request, response);
  }

  /**
   * After the JWT secret was changed the cookies signed with the old secret
   * stayed in the browser for 7 days: Matrix rejected them and the chat showed
   * no room until the user logged out.
   */
  @Test
  void replacesCookieThatIsNoLongerValid() throws Exception {
    when(request.getRemoteUser()).thenReturn(USER);
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie(MATRIX_JWT_COOKIE, "signed-with-old-secret") });
    when(matrixService.isValidJWTSessionToken("signed-with-old-secret")).thenReturn(false);

    filter.doFilter(request, response, chain);

    ArgumentCaptor<Cookie> cookie = ArgumentCaptor.forClass(Cookie.class);
    verify(response).addCookie(cookie.capture());
    assertNotNull(cookie.getValue());
    assertEquals(MATRIX_JWT_COOKIE, cookie.getValue().getName());
    assertEquals("fresh-token", cookie.getValue().getValue());
    assertEquals(604800, cookie.getValue().getMaxAge());
    verify(chain).doFilter(request, response);
  }

  @Test
  void expiresCookieWhenNobodyIsAuthenticated() throws Exception {
    when(request.getRemoteUser()).thenReturn(null);
    when(request.getCookies()).thenReturn(new Cookie[] { new Cookie(MATRIX_JWT_COOKIE, "any") });

    filter.doFilter(request, response, chain);

    ArgumentCaptor<Cookie> cookie = ArgumentCaptor.forClass(Cookie.class);
    verify(response).addCookie(cookie.capture());
    assertEquals(0, cookie.getValue().getMaxAge());
    verify(chain).doFilter(request, response);
  }
}
