// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.edition;

import dev.pixelcity.belegwerk.web.Problem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EditionTest {
  @Test
  void communityIsTheDefaultWithoutAPlugin() {
    assertEquals(Edition.COMMUNITY, Edition.load());
    assertEquals(3, Edition.COMMUNITY.maxMembers());
  }

  @Test
  void requireStopsAtTheLimitAndNullMeansUnlimited() {
    Edition.require("members", 3, 2);
    var e = assertThrows(Problem.class, () -> Edition.require("members", 3, 3));
    assertEquals(402, e.status);
    Edition.require("members", null, 1_000_000);
  }
}
