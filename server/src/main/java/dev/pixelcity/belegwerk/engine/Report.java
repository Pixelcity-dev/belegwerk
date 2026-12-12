// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import java.util.List;

/** Result of validating one file. {@code verdict}: valid | invalid | not_einvoice | unsupported. */
public record Report(
    String verdict,
    String fileName,
    String container,   // xml | pdf
    String syntax,      // UBL | CII | null
    String profile,     // e.g. "XRechnung 3.0", "ZUGFeRD EN 16931", "ZUGFeRD MINIMUM"
    String guideline,   // raw CustomizationID / GuidelineSpecifiedDocumentContextParameter
    String engine,      // which official validator decided, with versions
    String sha256,
    Detect.Summary summary,
    List<Issue> issues) {

  /** severity: error | warning | info. part: xml | pdfa. */
  public record Issue(String severity, String part, String ruleId, String location, Integer line, String message) {}

  public boolean valid() { return "valid".equals(verdict); }
  public long errors() { return issues.stream().filter(i -> i.severity().equals("error")).count(); }
  public long warnings() { return issues.stream().filter(i -> i.severity().equals("warning")).count(); }
}
