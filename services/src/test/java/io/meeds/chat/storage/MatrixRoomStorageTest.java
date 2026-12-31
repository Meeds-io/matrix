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
package io.meeds.chat.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import org.exoplatform.commons.utils.PropertyManager;
import org.exoplatform.social.core.space.spi.SpaceService;

import io.meeds.chat.dao.MatrixRoomDAO;
import io.meeds.chat.entity.RoomEntity;
import io.meeds.chat.entity.RoomStatus;
import io.meeds.chat.service.utils.MatrixConstants;

@ExtendWith(MockitoExtension.class)
class MatrixRoomStorageTest {

  @Mock
  private MatrixRoomDAO     matrixRoomDAO;

  @Mock
  private SpaceService      spaceService;

  @InjectMocks
  private MatrixRoomStorage matrixRoomStorage;

  private String            serverName;

  @BeforeEach
  void setUp() {
    serverName = PropertyManager.getProperty(MatrixConstants.MATRIX_SERVER_NAME);
    PropertyManager.setProperty(MatrixConstants.MATRIX_SERVER_NAME, "matrix.exo.tn");
  }

  @AfterEach
  void tearDown() {
    if (serverName == null) {
      System.clearProperty(MatrixConstants.MATRIX_SERVER_NAME);
      PropertyManager.refresh();
    } else {
      PropertyManager.setProperty(MatrixConstants.MATRIX_SERVER_NAME, serverName);
    }
  }

  @Test
  void getByIdAnswersNullForAnotherRoom() {
    when(matrixRoomDAO.findByEitherRoomId(anyString(), anyString())).thenReturn(List.of(room("!ABC"), room("!abc")));
    assertEquals("!abc", matrixRoomStorage.getById("!abc", false).getRoomId());

    when(matrixRoomDAO.findByEitherRoomId(anyString(), anyString())).thenReturn(List.of(room("!ABC")));
    assertNull(matrixRoomStorage.getById("!abc", false));
    assertNull(matrixRoomStorage.getById("!abc:matrix.exo.tn", true));
  }

  private RoomEntity room(String roomId) {
    RoomEntity roomEntity = new RoomEntity();
    roomEntity.setId(1L);
    roomEntity.setRoomId(roomId);
    roomEntity.setSpaceId(1L);
    roomEntity.setStatus(RoomStatus.ENABLED);
    return roomEntity;
  }
}
