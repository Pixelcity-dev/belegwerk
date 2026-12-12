// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * The JSON invoice model accepted by the API, the editor and the CLI. Amounts are decimals (never
 * floats). Documented in docs/API.md. {@code typeCode}: 380 invoice, 381 credit note, 384 corrected invoice.
 */
public record InvoiceData(
    String typeCode,
    String number,
    LocalDate issueDate,
    LocalDate dueDate,
    LocalDate deliveryDate,
    LocalDate periodStart,
    LocalDate periodEnd,
    String currency,
    String buyerReference,
    String orderReference,
    String precedingInvoice,
    LocalDate precedingInvoiceDate,
    String paymentTerms,
    String note,
    Party seller,
    Party buyer,
    Payment payment,
    List<Line> lines) {

  public record Party(String name, String street, String zip, String city, String country, String vatId,
                      String taxId, String email, String contactName, String contactPhone, String contactEmail) {}

  public record Payment(String iban, String bic, String accountName) {}

  /** vatCategory per UNTDID 5305: S standard, Z zero, E exempt, AE reverse charge, K intra-community, G export, O not subject. */
  public record Line(String name, String description, BigDecimal quantity, String unit, BigDecimal unitPrice,
                     String vatCategory, BigDecimal vatRate, String exemptionReason) {}

  /** Field-level problems the generator cannot recover from. KoSIT still has the final word on validity. */
  public List<String> missing() {
    var m = new ArrayList<String>();
    if (blank(number)) m.add("number");
    if (issueDate == null) m.add("issueDate");
    if (seller == null || blank(seller.name)) m.add("seller.name");
    if (buyer == null || blank(buyer.name)) m.add("buyer.name");
    if (dueDate == null && blank(paymentTerms)) m.add("dueDate|paymentTerms"); // BR-CO-25
    if (lines == null || lines.isEmpty()) m.add("lines");
    else for (int i = 0; i < lines.size(); i++) {
      Line l = lines.get(i);
      if (blank(l.name)) m.add("lines[" + i + "].name");
      if (l.quantity == null) m.add("lines[" + i + "].quantity");
      if (l.unitPrice == null) m.add("lines[" + i + "].unitPrice");
      if (l.vatRate == null) m.add("lines[" + i + "].vatRate");
    }
    return m;
  }

  public InvoiceData withNumber(String n) {
    return new InvoiceData(typeCode, n, issueDate, dueDate, deliveryDate, periodStart, periodEnd, currency,
        buyerReference, orderReference, precedingInvoice, precedingInvoiceDate, paymentTerms, note, seller, buyer, payment, lines);
  }

  static boolean blank(String s) { return s == null || s.isBlank(); }
}
