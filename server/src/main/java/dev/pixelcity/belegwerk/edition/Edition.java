// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.edition;

import dev.pixelcity.belegwerk.web.Problem;

import java.util.Map;
import java.util.ServiceLoader;

/**
 * What this installation may do. The open-source build runs as {@link #COMMUNITY}. The hosted cloud
 * adds a separate, proprietary jar that registers an {@link EditionProvider} (java.util.ServiceLoader)
 * and returns an edition without limits. A null limit means unlimited.
 *
 * Limits only stop creating new things. They never block reading, validating, downloading,
 * exporting or the archive integrity check, so a downgrade cannot lock anyone out of their data.
 * shortcut: a limit can be removed by anyone who forks the AGPL code; real exclusivity comes from the
 * paid features living in the private module, not from this check.
 */
public record Edition(String name, Integer maxMembers, Integer maxInvoicesPerMonth, Integer maxMailboxes, Integer maxOrganisations) {
  /** Proposed community limits; adjust here. maxOrganisations is part of the contract but nothing creates a second organisation yet. */
  public static final Edition COMMUNITY = new Edition("community", 3, 50, 1, 1);

  public static Edition load() {
    return ServiceLoader.load(EditionProvider.class).findFirst().map(EditionProvider::edition).orElse(COMMUNITY);
  }

  /** Throws 402 when {@code used} has already reached {@code max}. */
  public static void require(String limit, Integer max, long used) {
    if (max != null && used >= max) {
      throw new Problem(402, "limit_reached", "This edition allows at most " + max + " " + limit + "; the cloud edition has no limits",
          Map.of("limit", limit, "max", max));
    }
  }
}
