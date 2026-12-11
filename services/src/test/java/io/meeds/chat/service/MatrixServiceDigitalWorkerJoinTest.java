/*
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
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program; if not, write to the Free Software Foundation,
 * Inc., 51 Franklin Street, Fifth Floor, Boston, MA  02110-1301, USA.
 */
package io.meeds.chat.service;

import static io.meeds.chat.service.utils.MatrixConstants.MATRIX_ASYNC_ENABLED;
import static io.meeds.chat.service.utils.MatrixConstants.USER_MATRIX_ID;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import org.exoplatform.commons.api.settings.SettingService;
import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.services.cache.CacheService;
import org.exoplatform.services.organization.OrganizationService;
import org.exoplatform.social.core.identity.model.Identity;
import org.exoplatform.social.core.identity.model.Profile;
import org.exoplatform.social.core.manager.IdentityManager;
import org.exoplatform.social.core.storage.api.IdentityStorage;

import io.meeds.chat.model.Room;
import io.meeds.chat.service.utils.MatrixHttpClient;
import io.meeds.chat.service.utils.MatrixUserCall;
import io.meeds.chat.storage.MatrixRoomStorage;
import io.meeds.social.core.identity.service.AccountKindService;
import io.meeds.social.space.template.service.SpaceTemplateService;

/**
 * A digital worker joins, as itself, the direct message a person opens with
 * it, since an invited worker is neither pushed nor able to read the room; a
 * person is never joined on anyone's behalf (EXO-97175).
 */
@ExtendWith(MockitoExtension.class)
class MatrixServiceDigitalWorkerJoinTest {

  private static final String FULL_ROOM_ID = "!dm:matrix.exo.tn";

  @Mock
  private IdentityManager     identityManager;

  @Mock
  private AccountKindService  accountKindService;

  @Mock
  private MatrixHttpClient    matrixHttpClient;

  private MatrixService       matrixService;

  private String              previousAsync;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() throws Exception {
    matrixService = spy(new MatrixService(mock(MatrixRoomStorage.class),
                                          identityManager,
                                          mock(IdentityStorage.class),
                                          mock(OrganizationService.class),
                                          matrixHttpClient,
                                          mock(CacheService.class),
                                          mock(SettingService.class),
                                          mock(SpaceTemplateService.class)));
    ReflectionTestUtils.setField(matrixService, "accountKindService", accountKindService);
    lenient().doAnswer(invocation -> ((MatrixUserCall<Object>) invocation.getArgument(2)).call("token-of-" + invocation.getArgument(0)))
             .when(matrixService)
             .callAsUserOrThrow(anyString(), any(Duration.class), any(MatrixUserCall.class));
    lenient().doReturn(true).when(matrixService).holdsOnlyItsParticipants(any());
    Identity mary = new Identity("mary");
    Identity worker = new Identity("eva-worker");
    lenient().when(identityManager.getOrCreateUserIdentity("mary")).thenReturn(mary);
    lenient().when(identityManager.getOrCreateUserIdentity("eva-worker")).thenReturn(worker);
    // the kind kept on the worker's profile is unset: only its live memberships say it is a worker
    lenient().when(accountKindService.getDisplayedKind(worker)).thenReturn(null);
    lenient().when(accountKindService.computeAccountKind("eva-worker")).thenReturn("digitalWorker");
    previousAsync = PropertyManager.getProperty(MATRIX_ASYNC_ENABLED);
    PropertyManager.setProperty(MATRIX_ASYNC_ENABLED, "false");
  }

  @AfterEach
  void restoreAsync() {
    PropertyManager.setProperty(MATRIX_ASYNC_ENABLED, previousAsync == null ? "true" : previousAsync);
  }

  /**
   * The join runs on its own thread, so the request recording the room never
   * waits on the worker's login and join.
   * Mutant: the join run on the calling thread.
   *
   * @throws Exception never
   */
  @Test
  void theJoinRunsOffTheRequestThread() throws Exception {
    PropertyManager.setProperty(MATRIX_ASYNC_ENABLED, "true");
    CompletableFuture<String> joinThread = new CompletableFuture<>();
    doAnswer(invocation -> {
      joinThread.complete(Thread.currentThread().getName());
      return null;
    }).when(matrixHttpClient).joinRoom(anyString(), anyString(), any(Duration.class));

    matrixService.joinDigitalWorkersToDirectRoom(directRoom("mary", "eva-worker"), "mary");

    assertEquals("Digital worker direct message join Thread", joinThread.get(10, TimeUnit.SECONDS));
  }

  /**
   * Only the worker joins, with its own token; the person who opened the room
   * is not joined again.
   * Mutants: the worker check dropped (the person joined too) or the join
   * removed.
   *
   * @throws Exception never
   */
  @Test
  void theWorkerJoinsAsItselfAndThePersonIsLeftAlone() throws Exception {
    matrixService.joinDigitalWorkersToDirectRoom(directRoom("mary", "eva-worker"), "mary");

    verify(matrixHttpClient).joinRoom(eq(FULL_ROOM_ID), eq("token-of-eva-worker"), any(Duration.class));
    verify(matrixHttpClient, never()).joinRoom(anyString(), eq("token-of-mary"), any(Duration.class));
  }

  /**
   * A digital worker's direct message is sent only in a room of two: one
   * someone else is in is refused, nothing posted, and so is the message of
   * an account whose kind cannot be read; a person's direct message is not
   * checked.
   * The worker's kind is computed from its memberships, its profile's kind
   * being unset.
   * Mutants: the check dropped, the check applied to persons, an unreadable
   * kind taken as a person, the kind read from the profile.
   *
   * @throws Exception never
   */
  @Test
  void aWorkersDirectMessageIsSentOnlyInARoomOfTwo() throws Exception {
    Room room = directRoom("mary", "eva-worker");
    doReturn(room).when(matrixService).getOrCreateDirectMessagingRoom(anyString(), anyString());
    doReturn("$event").when(matrixService).sendMessage(anyString(), anyString(), anyString());
    doReturn(false).when(matrixService).holdsOnlyItsParticipants(room);

    assertThrows(IllegalAccessException.class, () -> matrixService.sendDirectMessage("eva-worker", "mary", "Hi Mary"));
    verify(matrixService, never()).sendMessage(eq("eva-worker"), anyString(), anyString());

    assertEquals("$event", matrixService.sendDirectMessage("mary", "eva-worker", "Hi"));
    // the person's message read no members: only the worker's first one did
    verify(matrixService, times(1)).holdsOnlyItsParticipants(room);

    when(accountKindService.computeAccountKind("zoe")).thenThrow(new IllegalStateException("unreadable"));
    assertThrows(IllegalAccessException.class, () -> matrixService.sendDirectMessage("zoe", "mary", "Hi Mary"));
    verify(matrixService, never()).sendMessage(eq("zoe"), anyString(), anyString());

    doReturn(true).when(matrixService).holdsOnlyItsParticipants(room);
    assertEquals("$event", matrixService.sendDirectMessage("eva-worker", "mary", "Hi Mary"));
  }

  /**
   * A recorded direct message someone else is in is not joined.
   * Mutant: the members check dropped.
   *
   * @throws Exception never
   */
  @Test
  void aRoomSomeoneElseIsInIsNotJoined() throws Exception {
    doReturn(false).when(matrixService).holdsOnlyItsParticipants(any());

    matrixService.joinDigitalWorkersToDirectRoom(directRoom("mary", "eva-worker"), "mary");

    verify(matrixHttpClient, never()).joinRoom(anyString(), anyString(), any(Duration.class));
  }

  /**
   * The members are read as the administrator and must all be one of the two
   * participants: the asker alone (the worker still invited) or both pass; a
   * third member, a participant with no Matrix id, a failed read or a room
   * missing a participant fail.
   * Mutants: a third member accepted, a failed read taken as two, the
   * participant or Matrix id guards dropped.
   *
   * @throws Exception never
   */
  @Test
  void aRoomHoldsOnlyItsParticipantsWhenNoOneElseIsJoined() throws Exception {
    doCallRealMethod().when(matrixService).holdsOnlyItsParticipants(any());
    ReflectionTestUtils.setField(matrixService, "matrixAccessToken", "admin-token");
    Identity mary = identityManager.getOrCreateUserIdentity("mary");
    Profile maryProfile = new Profile(mary);
    maryProfile.setProperty(USER_MATRIX_ID, "mary");
    mary.setProfile(maryProfile);
    Identity worker = identityManager.getOrCreateUserIdentity("eva-worker");
    Profile workerProfile = new Profile(worker);
    workerProfile.setProperty(USER_MATRIX_ID, "eva-worker");
    worker.setProfile(workerProfile);
    String maryId = matrixService.getUserFullMatrixID("mary");
    String workerId = matrixService.getUserFullMatrixID("eva-worker");
    String zoeId = matrixService.getUserFullMatrixID("zoe");
    Room room = directRoom("mary", "eva-worker");
    when(matrixHttpClient.getRoomMemberIds(eq(FULL_ROOM_ID), eq("admin-token"), any(Duration.class))).thenReturn(Set.of(maryId),
                                                                                                                Set.of(maryId, workerId),
                                                                                                                Set.of(maryId, workerId, zoeId));

    assertTrue(matrixService.holdsOnlyItsParticipants(room));
    assertTrue(matrixService.holdsOnlyItsParticipants(room));
    assertFalse(matrixService.holdsOnlyItsParticipants(room));

    // the members would pass: the room missing a participant, then the worker with no Matrix id, fail on their own
    when(matrixHttpClient.getRoomMemberIds(anyString(), anyString(), any(Duration.class))).thenReturn(Set.of(maryId));
    assertFalse(matrixService.holdsOnlyItsParticipants(directRoom("mary", null)));
    workerProfile.setProperty(USER_MATRIX_ID, null);
    assertFalse(matrixService.holdsOnlyItsParticipants(room));
    workerProfile.setProperty(USER_MATRIX_ID, "eva-worker");
    assertTrue(matrixService.holdsOnlyItsParticipants(room));

    when(matrixHttpClient.getRoomMemberIds(anyString(), anyString(), any(Duration.class))).thenThrow(new IOException("down"));
    assertFalse(matrixService.holdsOnlyItsParticipants(room));
  }

  /**
   * Two persons, a space room, a room with no id and a worker whose kind
   * cannot be read join nobody.
   *
   * @throws Exception never
   */
  @Test
  void personsSpaceRoomsAndUnreadableKindsJoinNobody() throws Exception {
    when(accountKindService.computeAccountKind("zoe")).thenThrow(new IllegalStateException("unreadable"));
    Room spaceRoom = directRoom("mary", "eva-worker");
    spaceRoom.setSpaceId(12L);
    Room noId = directRoom("mary", "eva-worker");
    noId.setRoomId(null);

    matrixService.joinDigitalWorkersToDirectRoom(directRoom("mary", "zoe"), null);
    matrixService.joinDigitalWorkersToDirectRoom(spaceRoom, null);
    matrixService.joinDigitalWorkersToDirectRoom(noId, null);
    matrixService.joinDigitalWorkersToDirectRoom(null, null);

    verify(matrixHttpClient, never()).joinRoom(anyString(), anyString(), any(Duration.class));
  }

  /**
   * A worker that opened the room itself is already joined to it: no join.
   * Mutant: the opener check dropped.
   *
   * @throws Exception never
   */
  @Test
  void aWorkerThatOpenedTheRoomIsNotJoinedAgain() throws Exception {
    matrixService.joinDigitalWorkersToDirectRoom(directRoom("eva-worker", "mary"), "eva-worker");

    verify(matrixHttpClient, never()).joinRoom(anyString(), anyString(), any(Duration.class));
  }

  /**
   * A join Synapse refuses is logged and swallowed: the room stays recorded.
   *
   * @throws Exception never
   */
  @Test
  void aRefusedJoinIsSwallowed() throws Exception {
    doThrow(new java.io.IOException("refused")).when(matrixHttpClient).joinRoom(anyString(), anyString(), any(Duration.class));

    matrixService.joinDigitalWorkersToDirectRoom(directRoom("eva-worker", "mary"), null);

    verify(matrixHttpClient).joinRoom(eq(FULL_ROOM_ID), eq("token-of-eva-worker"), any(Duration.class));
  }

  private Room directRoom(String firstParticipant, String secondParticipant) {
    Room room = new Room();
    room.setRoomId(FULL_ROOM_ID);
    room.setFirstParticipant(firstParticipant);
    room.setSecondParticipant(secondParticipant);
    return room;
  }
}
