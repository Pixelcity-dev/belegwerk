// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import de.kosit.validationtool.api.Check;
import de.kosit.validationtool.api.Configuration;
import de.kosit.validationtool.api.InputFactory;
import de.kosit.validationtool.api.XmlError;
import de.kosit.validationtool.impl.DefaultCheck;
import de.kosit.validationtool.impl.xml.ProcessorProvider;
import org.mustangproject.ZUGFeRD.ZUGFeRDImporter;
import org.mustangproject.validator.EPart;
import org.mustangproject.validator.PDFValidator;
import org.mustangproject.validator.ValidationContext;
import org.mustangproject.validator.ValidationResultItem;
import org.mustangproject.validator.ZUGFeRDValidator;
import org.oclc.purl.dsdl.svrl.FailedAssert;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * Validates e-invoices. The official KoSIT validator decides validity wherever its XRechnung
 * configuration has a scenario. Mustangproject is used only for the PDF/A part of hybrid PDFs and
 * for ZUGFeRD profiles KoSIT has no scenario for (BASIC, EXTENDED).
 */
public final class Validator {
  public static final String KOSIT_VERSION = "1.6.3";
  public static final String MUSTANG_VERSION = "2.27.0";

  private final Check kosit;
  private final String kositName;

  public Validator(Path configDir) {
    configDir = configDir.toAbsolutePath().normalize(); // KoSIT compares URIs literally; ".." breaks resolution
    Configuration cfg = Configuration.load(configDir.resolve("scenarios.xml").toUri(), configDir.toUri())
        .build(ProcessorProvider.getProcessor());
    this.kosit = new DefaultCheck(cfg);
    this.kositName = "KoSIT validator " + KOSIT_VERSION + ", " + cfg.getName() + " (" + cfg.getDate() + ")";
  }

  public String engineName() { return kositName; }

  public Report validate(String fileName, byte[] bytes, boolean warningsAsErrors) {
    String sha = Hashes.sha256(bytes);
    if (Detect.isPdf(bytes)) return validatePdf(fileName, bytes, sha, warningsAsErrors);
    if (!Detect.looksLikeXml(bytes)) {
      return new Report("unsupported", fileName, null, null, null, null, null, sha, null,
          List.of(issue("error", "xml", "BW-FORMAT", "Die Datei ist weder XML noch PDF. / The file is neither XML nor PDF.")));
    }
    return validateXml(fileName, bytes, "xml", sha, List.of(), warningsAsErrors);
  }

  private Report validatePdf(String fileName, byte[] pdf, String sha, boolean warningsAsErrors) {
    List<Report.Issue> pdfIssues = pdfa(fileName, pdf);
    byte[] xml;
    try {
      xml = new ZUGFeRDImporter(new ByteArrayInputStream(pdf)).getRawXML();
    } catch (RuntimeException e) {
      xml = null;
    }
    if (xml == null || xml.length == 0) {
      var issues = new ArrayList<>(pdfIssues);
      issues.add(issue("error", "xml", "BW-NO-XML",
          "Die PDF enthält keine eingebetteten Rechnungsdaten (XML). Eine reine PDF ist keine E-Rechnung. / "
              + "The PDF contains no embedded invoice XML. A plain PDF is not an e-invoice."));
      return new Report("not_einvoice", fileName, "pdf", null, null, null, null, sha, null, issues);
    }
    return validateXml(fileName, xml, "pdf", sha, pdfIssues, warningsAsErrors);
  }

  private Report validateXml(String fileName, byte[] xml, String container, String sha,
                             List<Report.Issue> pdfIssues, boolean warningsAsErrors) {
    Detect.Info info;
    try {
      info = Detect.inspect(xml);
    } catch (Detect.Rejected e) {
      var issues = new ArrayList<>(pdfIssues);
      issues.add(issue("error", "xml", "BW-XML", e.getMessage()));
      return new Report("invalid", fileName, container, null, null, null, null, sha, null, issues);
    }
    var issues = new ArrayList<>(pdfIssues);

    if (info.profile() != null && (info.profile().endsWith("MINIMUM") || info.profile().endsWith("BASIC-WL"))) {
      issues.add(issue("error", "xml", "BW-PROFILE",
          "Das Profil " + info.profile() + " enthält keine Rechnungspositionen und erfüllt EN 16931 nicht. "
              + "Es ist keine gültige E-Rechnung im B2B-Verkehr. / The profile " + info.profile()
              + " has no invoice lines and does not meet EN 16931. It is not a valid e-invoice for B2B."));
      return new Report("not_einvoice", fileName, container, info.syntax(), info.profile(), info.guideline(), null, sha, info.summary(), issues);
    }

    String engine;
    boolean accepted;
    if (info.profile() != null && (info.profile().endsWith("BASIC") || info.profile().endsWith("EXTENDED"))) {
      engine = "Mustangproject " + MUSTANG_VERSION + " (KoSIT has no scenario for this profile)";
      accepted = mustangXml(fileName, xml, issues);
    } else {
      engine = kositName;
      accepted = kosit(fileName, xml, issues);
    }
    boolean pdfOk = pdfIssues.stream().noneMatch(i -> i.severity().equals("error"));
    boolean warningsBlock = warningsAsErrors && issues.stream().anyMatch(i -> i.severity().equals("warning"));
    String verdict = accepted && pdfOk && !warningsBlock ? "valid" : "invalid";
    return new Report(verdict, fileName, container, info.syntax(), info.profile(), info.guideline(), engine, sha, info.summary(), issues);
  }

  private boolean kosit(String fileName, byte[] xml, List<Report.Issue> out) {
    var result = kosit.checkInput(InputFactory.read(xml, fileName));
    for (String err : result.getProcessingErrors()) out.add(issue("error", "xml", "KOSIT", err));
    for (XmlError e : result.getSchemaViolations()) {
      String sev = e.getSeverity() == XmlError.Severity.SEVERITY_WARNING ? "warning" : "error";
      out.add(new Report.Issue(sev, "xml", "XSD", null, e.getRowNumber(), e.getMessage()));
    }
    for (FailedAssert fa : result.getFailedAsserts()) {
      out.add(new Report.Issue(severity(fa.getFlag()), "xml", fa.getId(), fa.getLocation(), null, text(fa)));
    }
    return result.isAcceptable();
  }

  private static boolean mustangXml(String fileName, byte[] xml, List<Report.Issue> out) {
    var v = new ZUGFeRDValidator();
    v.disableNotices();
    v.validate(xml, fileName.endsWith(".xml") ? fileName : fileName + ".xml");
    for (ValidationResultItem r : v.getContext().getResults()) {
      if (r.getPart() == EPart.pdf) continue;
      out.add(new Report.Issue(severity(r.getSeverity().name()), "xml", r.getID(), r.getLocation(), null, r.getMessage()));
    }
    return v.getContext().isValid();
  }

  private static List<Report.Issue> pdfa(String fileName, byte[] pdf) {
    var ctx = new ValidationContext(LoggerFactory.getLogger(Validator.class));
    var pv = new PDFValidator(ctx);
    try {
      pv.setFilenameAndContents(fileName, pdf);
      pv.validate();
    } catch (Exception e) {
      return List.of(issue("error", "pdfa", "PDFA", "PDF/A-Prüfung nicht möglich / PDF/A check failed: " + e.getMessage()));
    }
    return ctx.getResults().stream()
        .filter(r -> r.getPart() == EPart.pdf || r.getPart() == null)
        .map(r -> new Report.Issue(severity(r.getSeverity().name()), "pdfa",
            r.getSection() != 0 ? "PDFA-" + r.getSection() : "PDFA", r.getLocation(), null, r.getMessage()))
        .collect(Collectors.toList());
  }

  private static String severity(String flag) {
    if (flag == null) return "error";
    return switch (flag.toLowerCase()) {
      case "warning" -> "warning";
      case "information", "info", "notice" -> "info";
      default -> "error";
    };
  }

  private static String text(FailedAssert fa) {
    if (fa.getText() == null) return "";
    return fa.getText().getContent().stream().map(String::valueOf).collect(Collectors.joining()).strip();
  }

  private static Report.Issue issue(String sev, String part, String id, String msg) {
    return new Report.Issue(sev, part, id, null, null, msg);
  }

  static String utf8(byte[] b) { return new String(b, StandardCharsets.UTF_8); }
}
