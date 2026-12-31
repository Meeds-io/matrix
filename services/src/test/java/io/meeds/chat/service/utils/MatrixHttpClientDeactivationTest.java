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
package io.meeds.chat.service.utils;

import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_SERVER_URL;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import org.exoplatform.commons.utils.PropertyManager;

import com.sun.net.httpserver.HttpServer;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * The deactivation of an account against a local HTTP server. The answers are
 * the ones of a live Synapse 1.155.0, kept verbatim under
 * {@code /synapse-1.155.0/}.
 */
class MatrixHttpClientDeactivationTest {

  private final MatrixHttpClient matrixHttpClient = new MatrixHttpClient();

  private final CountDownLatch   released         = new CountDownLatch(1);

  private HttpServer             server;

  private ExecutorService        executor;

  private String                 previousServerUrl;

  private volatile String        requestedPath;

  private volatile int           status           = 200;

  private volatile String        body             = recorded("deactivate-response.json");

  private volatile boolean       stalled;

  @BeforeEach
  void startServer() throws IOException {
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    executor = Executors.newCachedThreadPool();
    server.setExecutor(executor);
    server.createContext("/", exchange -> {
      requestedPath = exchange.getRequestURI().getRawPath();
      byte[] answer = body.getBytes(StandardCharsets.UTF_8);
      exchange.sendResponseHeaders(status, stalled ? 0 : answer.length);
      try (OutputStream output = exchange.getResponseBody()) {
        if (stalled) {
          output.flush();
          released.await(1, TimeUnit.MINUTES);
        }
        output.write(answer);
      } catch (InterruptedException _) {
        Thread.currentThread().interrupt();
      }
    });
    server.start();
    previousServerUrl = PropertyManager.getProperty(MATRIX_SERVER_URL);
    PropertyManager.setProperty(MATRIX_SERVER_URL, "http://localhost:" + server.getAddress().getPort());
  }

  @AfterEach
  void stopServer() {
    released.countDown();
    server.stop(0);
    executor.shutdownNow();
    if (previousServerUrl != null) {
      PropertyManager.setProperty(MATRIX_SERVER_URL, previousServerUrl);
    }
  }

  @Test
  void theAccountIdIsEncodedInTheAddress() {
    assertTrue(deactivate("@user/a+b:matrix.meeds.tn"));
    assertEquals("/_synapse/admin/v1/deactivate/%40user%2Fa%2Bb%3Amatrix.meeds.tn", requestedPath);
  }

  @Test
  void anUnknownAccountCountsAsDeactivated() {
    status = 404;
    body = recorded("deactivate-unknown-response.json");

    assertTrue(deactivate("@unknown:matrix.meeds.tn"));
  }

  @Test
  void anyOtherRefusalIsAFailure() {
    status = 404;
    body = recorded("deactivate-wrong-path-response.json");
    assertFalse(deactivate("@user:matrix.meeds.tn"));

    body = "<html>Not Found</html>";
    assertFalse(deactivate("@user:matrix.meeds.tn"));

    status = 403;
    body = recorded("deactivate-not-admin-response.json");
    assertFalse(deactivate("@user:matrix.meeds.tn"));
  }

  @Test
  void aServerThatDoesNotAnswerIsAFailure() {
    stalled = true;

    assertTimeoutPreemptively(Duration.ofSeconds(30), () -> assertFalse(deactivate("@user:matrix.meeds.tn")));

    server.stop(0);
    assertFalse(deactivate("@user:matrix.meeds.tn"));
  }

  @Test
  void aFailureIsLeftToTheCallerToReportAsAnError() {
    ListAppender<ILoggingEvent> log = new ListAppender<>();
    log.start();
    Logger logger = (Logger) LoggerFactory.getLogger(MatrixHttpClient.class.toString());
    logger.addAppender(log);
    try {
      status = 403;
      body = recorded("deactivate-not-admin-response.json");
      assertFalse(deactivate("@user:matrix.meeds.tn"));
      server.stop(0);
      assertFalse(deactivate("@user:matrix.meeds.tn"));
    } finally {
      logger.detachAppender(log);
    }

    assertEquals(List.of(Level.WARN, Level.WARN), log.list.stream().map(ILoggingEvent::getLevel).toList());
  }

  private static String recorded(String answer) {
    try (InputStream file = MatrixHttpClientDeactivationTest.class.getResourceAsStream("/synapse-1.155.0/" + answer)) {
      return new String(file.readAllBytes(), StandardCharsets.UTF_8);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private boolean deactivate(String account) {
    return matrixHttpClient.disableAccount(account, false, "token");
  }
}
