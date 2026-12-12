// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/** Golden test against the official KoSIT XRechnung test suite (version pinned in scripts/fetch-kosit.sh). */
class CorpusTest {
  static Validator validator;
  static Path suite;

  @BeforeAll
  static void init() {
    validator = TestEnv.validator();
    suite = Path.of(System.getProperty("kosit.suite.dir"), "instances");
  }

  @TestFactory
  Stream<DynamicTest> everyOfficialInstanceIsAccepted() throws Exception {
    var files = Files.walk(suite).filter(p -> p.toString().endsWith(".xml")).sorted().toList();
    assertTrue(files.size() >= 80, "corpus missing or incomplete: " + files.size());
    return files.stream().map(p -> DynamicTest.dynamicTest(suite.relativize(p).toString(), () -> {
      Report r = validator.validate(p.getFileName().toString(), Files.readAllBytes(p), false);
      assertEquals("valid", r.verdict(), () -> r.issues().toString());
      assertNotNull(r.syntax());
      assertTrue(r.profile().startsWith("XRechnung 3.0"), r.profile());
    }));
  }

  @Test
  void missingBuyerReferenceIsRejectedWithRuleId() throws Exception {
    String xml = Files.readString(suite.resolve("standard/01.01a-INVOICE_ubl.xml"));
    String broken = xml.replaceFirst("<cbc:BuyerReference>[^<]*</cbc:BuyerReference>", "");
    assertNotEquals(xml, broken);
    Report r = validator.validate("broken.xml", broken.getBytes(StandardCharsets.UTF_8), false);
    assertEquals("invalid", r.verdict());
    assertTrue(r.issues().stream().anyMatch(i -> "BR-DE-15".equals(i.ruleId()) && i.severity().equals("error")), r.issues().toString());
  }

  @Test
  void doctypeIsRejectedBeforeAnyParserSeesIt() {
    String xxe = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///etc/passwd\">]><x>&e;</x>";
    Report r = validator.validate("xxe.xml", xxe.getBytes(StandardCharsets.UTF_8), false);
    assertEquals("invalid", r.verdict());
    assertEquals("BW-XML", r.issues().getFirst().ruleId());
    assertFalse(r.issues().toString().contains("root:"));
  }

  @Test
  void minimumProfileIsNotAnEInvoice() {
    String min = """
        <rsm:CrossIndustryInvoice xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
          xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
          <rsm:ExchangedDocumentContext><ram:GuidelineSpecifiedDocumentContextParameter>
            <ram:ID>urn:factur-x.eu:1p0:minimum</ram:ID></ram:GuidelineSpecifiedDocumentContextParameter>
          </rsm:ExchangedDocumentContext></rsm:CrossIndustryInvoice>""";
    Report r = validator.validate("min.xml", min.getBytes(StandardCharsets.UTF_8), false);
    assertEquals("not_einvoice", r.verdict());
    assertEquals("ZUGFeRD MINIMUM", r.profile());
  }

  @Test
  void plainPdfIsNotAnEInvoice() throws Exception {
    var out = new java.io.ByteArrayOutputStream();
    try (var doc = new org.apache.pdfbox.pdmodel.PDDocument()) {
      doc.addPage(new org.apache.pdfbox.pdmodel.PDPage());
      doc.save(out);
    }
    Report r = validator.validate("scan.pdf", out.toByteArray(), false);
    assertEquals("not_einvoice", r.verdict());
    assertTrue(r.issues().stream().anyMatch(i -> "BW-NO-XML".equals(i.ruleId())));
    assertTrue(r.issues().stream().anyMatch(i -> "pdfa".equals(i.part()) && i.severity().equals("error")), "a plain PDF is not PDF/A");
  }

  @Test
  void plainTextIsUnsupported() {
    assertEquals("unsupported", validator.validate("a.txt", "hello".getBytes(), false).verdict());
  }
}
