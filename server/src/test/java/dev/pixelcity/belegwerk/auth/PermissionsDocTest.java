// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.auth;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.*;

/** docs/PERMISSIONS.md is the human-readable copy of Auth.PERMISSIONS; this test keeps them identical. */
class PermissionsDocTest {
  @Test
  void docMatchesCode() throws Exception {
    var lines = Files.readAllLines(Path.of("../docs/PERMISSIONS.md"));
    var doc = new HashMap<String, Set<String>>();
    String[] header = null;
    for (String l : lines) {
      if (!l.startsWith("|") || l.startsWith("| ---")) continue;
      String[] cells = l.substring(1, l.length() - 1).split("\\|");
      for (int i = 0; i < cells.length; i++) cells[i] = cells[i].strip();
      if (header == null) { header = cells; continue; }
      var roles = new TreeSet<String>();
      for (int i = 1; i < cells.length; i++) if (cells[i].equals("yes")) roles.add(header[i]);
      doc.put(cells[0].replace("`", ""), roles);
    }
    var code = new HashMap<String, Set<String>>();
    Auth.PERMISSIONS.forEach((k, v) -> code.put(k, new TreeSet<>(v)));
    assertEquals(code, doc);
  }

  @Test
  void passwordsAndSecretsRoundTrip() {
    String h = Crypto.hashPassword("korrekt-pferd-batterie");
    assertTrue(h.startsWith("$argon2id$v=19$m=19456,t=2,p=1$"));
    assertTrue(Crypto.checkPassword("korrekt-pferd-batterie", h));
    assertFalse(Crypto.checkPassword("korrekt-pferd-batteriE", h));
    byte[] key = new byte[32];
    byte[] box = Crypto.encrypt(key, "imap-passwort");
    assertEquals("imap-passwort", Crypto.decrypt(key, box));
    box[box.length - 1] ^= 1;
    byte[] tampered = box;
    assertThrows(IllegalStateException.class, () -> Crypto.decrypt(key, tampered));
  }

  @Test
  void ibanChecksum() {
    assertTrue(dev.pixelcity.belegwerk.web.Api.validIban("DE02120300000000202051"));
    assertFalse(dev.pixelcity.belegwerk.web.Api.validIban("DE03120300000000202051"));
  }

  @Test
  void numberPattern() {
    assertEquals("RE-2026-0042", dev.pixelcity.belegwerk.invoices.Outgoing.formatNumber("RE-{YYYY}-{NNNN}", 2026, 42));
    assertEquals("26/7", dev.pixelcity.belegwerk.invoices.Outgoing.formatNumber("{YY}/{N}", 2026, 7));
    assertFalse(dev.pixelcity.belegwerk.invoices.Outgoing.validPattern("RE-{YYYY}"));
  }
}
