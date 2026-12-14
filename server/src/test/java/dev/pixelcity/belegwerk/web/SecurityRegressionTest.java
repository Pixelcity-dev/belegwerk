// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.web;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class SecurityRegressionTest {

  /**
   * Archived XML with a DOCTYPE (and so an external entity) must be refused before any renderer,
   * including Mustang's visualiser, sees it.
   */
  @Test
  void archivedXmlWithDoctypeIsRefusedBeforeRendering() throws Exception {
    Path secret = Files.createTempFile("bw-secret", ".txt");
    Files.writeString(secret, "BW-SECRET-MARKER");
    String xxe = """
        <?xml version="1.0" encoding="UTF-8"?>
        <!DOCTYPE rsm [<!ENTITY ext SYSTEM "%s">]>
        <rsm:CrossIndustryInvoice xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100">&ext;</rsm:CrossIndustryInvoice>
        """.formatted(secret.toUri());

    var p = assertThrows(dev.pixelcity.belegwerk.web.Problem.class,
        () -> Api.invoiceXml(xxe.getBytes(StandardCharsets.UTF_8)));
    assertEquals(422, p.status);
  }

  /** A plain invoice without a DOCTYPE passes through unchanged. */
  @Test
  void plainInvoiceXmlIsReturnedUnchanged() {
    byte[] xml = "<?xml version=\"1.0\" encoding=\"UTF-8\"?><root/>".getBytes(StandardCharsets.UTF_8);
    assertArrayEquals(xml, Api.invoiceXml(xml));
  }
}
