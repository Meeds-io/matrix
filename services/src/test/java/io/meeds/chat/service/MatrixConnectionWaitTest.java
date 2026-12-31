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

import static io.meeds.chat.service.utils.MatrixConstants.DEFAULT_CONNECTION_RETRY_ATTEMPTS;
import static io.meeds.chat.service.utils.MatrixConstants.DEFAULT_CONNECTION_RETRY_DELAY;
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_CONNECTION_RETRY_ATTEMPTS;
import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_CONNECTION_RETRY_DELAY;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.storage.api.IdentityStorage;

import io.meeds.chat.service.utils.AsyncTaskUtils;
import io.meeds.chat.service.utils.MatrixHttpClient;
import io.meeds.chat.storage.MatrixRoomStorage;
import io.meeds.social.space.template.service.SpaceTemplateService;

/**
 * The wait for the connection to the chat server, which starts with the
 * platform on a thread of its own.
 */
class MatrixConnectionWaitTest {

  private final MatrixHttpClient          matrixHttpClient = mock(MatrixHttpClient.class);

  private final AtomicReference<Runnable> connection       = new AtomicReference<>();

  private MatrixService                   matrixService;

  @BeforeEach
  void startTheConnection() {
    PropertyManager.setProperty(MATRIX_CONNECTION_RETRY_ATTEMPTS, "1");
    matrixService = new MatrixService(mock(MatrixRoomStorage.class),
                                      mock(IdentityManager.class),
                                      mock(IdentityStorage.class),
                                      mock(OrganizationService.class),
                                      matrixHttpClient,
                                      mock(CacheService.class),
                                      mock(SettingService.class),
                                      mock(SpaceTemplateService.class));
    // the test runs the connection itself, once the wait has started
    try (MockedStatic<AsyncTaskUtils> asyncTasks = mockStatic(AsyncTaskUtils.class)) {
      asyncTasks.when(() -> AsyncTaskUtils.runAsync(anyString(), any())).thenAnswer(invocation -> {
        connection.set(invocation.getArgument(1));
        return null;
      });
      matrixService.init();
    }
  }

  @AfterEach
  void restoreTheDefaultAttempts() {
    PropertyManager.setProperty(MATRIX_CONNECTION_RETRY_ATTEMPTS, String.valueOf(DEFAULT_CONNECTION_RETRY_ATTEMPTS));
    PropertyManager.setProperty(MATRIX_CONNECTION_RETRY_DELAY, String.valueOf(DEFAULT_CONNECTION_RETRY_DELAY));
  }

  @Test
  void theWaitEndsOnceTheChatServerIsConnected() throws Exception {
    ReflectionTestUtils.setField(matrixService, "matrixAccessToken", "token");

    assertTrue(isAvailableAfterTheWait());
  }

  @Test
  void theWaitEndsWhenTheConnectionFailsToo() throws Exception {
    when(matrixHttpClient.getAccessToken(any())).thenThrow(new IOException("Connection refused"));

    assertFalse(isAvailableAfterTheWait());
  }

  @Test
  void theWaitIsLongerThanTheConfiguredAttemptsAndBounded() throws Exception {
    PropertyManager.setProperty(MATRIX_CONNECTION_RETRY_ATTEMPTS, "3");
    PropertyManager.setProperty(MATRIX_CONNECTION_RETRY_DELAY, "20");
    // a connection that never ends
    CountDownLatch connectionAttempts = mock(CountDownLatch.class);
    ReflectionTestUtils.setField(matrixService, "connectionAttempts", connectionAttempts);

    matrixService.waitForConnectionAttempts();

    // 3 attempts, each one with its delay of 20 s and 30 s for its calls
    verify(connectionAttempts).await(150, TimeUnit.SECONDS);
  }

  private boolean isAvailableAfterTheWait() throws Exception {
    AtomicReference<Boolean> available = new AtomicReference<>();
    Thread step = new Thread(() -> {
      try {
        matrixService.waitForConnectionAttempts();
        available.set(matrixService.isServiceAvailable());
      } catch (InterruptedException _) {
        Thread.currentThread().interrupt();
      }
    });
    step.setDaemon(true);
    step.start();
    step.join(300);
    assertNull(available.get(), "The wait ended before the connection");

    connection.get().run();
    step.join(5000);

    return available.get();
  }
}
