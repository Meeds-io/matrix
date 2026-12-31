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
package io.meeds.chat.upgrade;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;

import org.exoplatform.container.xml.InitParams;

import io.meeds.chat.service.MatrixSynchronizationService;

class UserAccountsClosingUpgradePluginTest {

  private final MatrixSynchronizationService      synchronizationService = mock(MatrixSynchronizationService.class);

  private final UserAccountsClosingUpgradePlugin plugin                 =
                                                        new UserAccountsClosingUpgradePlugin(new InitParams(),
                                                                                             synchronizationService);

  @Test
  void theUpgradeClosesTheAccounts() {
    plugin.processUpgrade("7.2.0", "8.0.0");

    verify(synchronizationService).closeAccountsOfDeletedAndDisabledUsers();
  }

  @Test
  void aFailureFailsTheUpgrade() {
    doThrow(new IllegalStateException()).when(synchronizationService).closeAccountsOfDeletedAndDisabledUsers();

    assertThrows(IllegalStateException.class, () -> plugin.processUpgrade("7.2.0", "8.0.0"));
  }
}
