// SPDX-License-Identifier: AGPL-3.0-only
package dev.pixelcity.belegwerk.engine;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/** Format and profile detection plus a few header fields, parsed with DTDs and entities disabled. */
public final class Detect {
  private Detect() {}

  public static final class Rejected extends Exception {
    Rejected(String m) { super(m); }
  }

  public record Info(String syntax, String profile, String guideline, Summary summary) {}

  /** Header fields used for the inbox list and de-duplication. Any field may be null. */
  public record Summary(String number, LocalDate issueDate, String typeCode, String sellerName, String sellerVatId,
                        String buyerName, BigDecimal grossAmount, BigDecimal payableAmount, String currency) {}

  static final String UBL_INV = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2";
  static final String UBL_CN = "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2";
  static final String CII = "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100";

  public static boolean isPdf(byte[] b) {
    return b.length > 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F';
  }

  public static boolean looksLikeXml(byte[] b) {
    int i = 0;
    if (b.length >= 3 && (b[0] & 0xff) == 0xEF && (b[1] & 0xff) == 0xBB && (b[2] & 0xff) == 0xBF) i = 3;
    while (i < b.length && Character.isWhitespace(b[i])) i++;
    return i < b.length && b[i] == '<';
  }

  public static Document parse(byte[] xml) throws Rejected {
    try {
      var f = DocumentBuilderFactory.newInstance();
      f.setNamespaceAware(true);
      f.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
      f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
      f.setFeature("http://xml.org/sax/features/external-general-entities", false);
      f.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
      f.setXIncludeAware(false);
      f.setExpandEntityReferences(false);
      var db = f.newDocumentBuilder();
      db.setErrorHandler(null);
      return db.parse(new ByteArrayInputStream(xml));
    } catch (SAXException e) {
      throw new Rejected("Die XML-Datei ist nicht wohlgeformt oder enthält eine DOCTYPE-Deklaration. / "
          + "The XML is not well-formed or contains a DOCTYPE declaration: " + e.getMessage());
    } catch (ParserConfigurationException | IOException e) {
      throw new IllegalStateException(e);
    }
  }

  public static Info inspect(byte[] xml) throws Rejected {
    Element root = parse(xml).getDocumentElement();
    String ns = root.getNamespaceURI();
    String name = root.getLocalName();
    if (CII.equals(ns) && "CrossIndustryInvoice".equals(name)) {
      String g = text(root, "ExchangedDocumentContext", "GuidelineSpecifiedDocumentContextParameter", "ID");
      return new Info("CII", profile(g, "CII"), g, ciiSummary(root));
    }
    if ((UBL_INV.equals(ns) && "Invoice".equals(name)) || (UBL_CN.equals(ns) && "CreditNote".equals(name))) {
      String g = text(root, "CustomizationID");
      return new Info("UBL", profile(g, "UBL"), g, ublSummary(root));
    }
    throw new Rejected("Kein unterstütztes Rechnungsformat (erwartet UBL 2.1 Invoice/CreditNote oder UN/CEFACT CII). "
        + "/ Unsupported document type (expected UBL 2.1 Invoice/CreditNote or UN/CEFACT CII). Root: " + name);
  }

  static String profile(String g, String syntax) {
    if (g == null) return null;
    String s = g.toLowerCase();
    String xr = s.contains("xrechnung_3.0") ? "XRechnung 3.0" : s.contains("xrechnung_2") ? "XRechnung 2.x" : null;
    if (xr != null) {
      if (s.contains("extension")) return xr + " Extension";
      if (s.contains("cvd")) return xr + " CVD";
      return xr;
    }
    if (s.contains("factur-x.eu:1p0:minimum")) return "ZUGFeRD MINIMUM";
    if (s.contains("factur-x.eu:1p0:basicwl")) return "ZUGFeRD BASIC-WL";
    if (s.contains("factur-x.eu:1p0:basic")) return "ZUGFeRD BASIC";
    if (s.contains("factur-x.eu:1p0:extended")) return "ZUGFeRD EXTENDED";
    if (s.equals("urn:cen.eu:en16931:2017")) return syntax.equals("CII") ? "ZUGFeRD EN 16931" : "EN 16931";
    if (s.contains("peppol")) return "Peppol BIS Billing 3.0";
    return null;
  }

  private static Summary ciiSummary(Element r) {
    String date = text(r, "ExchangedDocument", "IssueDateTime", "DateTimeString");
    Element agr = child(child(r, "SupplyChainTradeTransaction"), "ApplicableHeaderTradeAgreement");
    Element set = child(child(r, "SupplyChainTradeTransaction"), "ApplicableHeaderTradeSettlement");
    Element seller = child(agr, "SellerTradeParty");
    String vat = null;
    for (Node n = seller == null ? null : seller.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element e && "SpecifiedTaxRegistration".equals(e.getLocalName())) {
        Element id = child(e, "ID");
        if (id != null && "VA".equals(id.getAttribute("schemeID"))) vat = id.getTextContent().strip();
      }
    }
    return new Summary(
        text(r, "ExchangedDocument", "ID"),
        parseDate(date, DateTimeFormatter.BASIC_ISO_DATE),
        text(r, "ExchangedDocument", "TypeCode"),
        text(seller, "Name"), vat, text(child(agr, "BuyerTradeParty"), "Name"),
        decimal(text(set, "SpecifiedTradeSettlementHeaderMonetarySummation", "GrandTotalAmount")),
        decimal(text(set, "SpecifiedTradeSettlementHeaderMonetarySummation", "DuePayableAmount")),
        text(set, "InvoiceCurrencyCode"));
  }

  private static Summary ublSummary(Element r) {
    Element seller = child(child(r, "AccountingSupplierParty"), "Party");
    Element buyer = child(child(r, "AccountingCustomerParty"), "Party");
    String type = text(r, "InvoiceTypeCode");
    return new Summary(
        text(r, "ID"),
        parseDate(text(r, "IssueDate"), DateTimeFormatter.ISO_LOCAL_DATE),
        type != null ? type : text(r, "CreditNoteTypeCode"),
        partyName(seller), text(seller, "PartyTaxScheme", "CompanyID"), partyName(buyer),
        decimal(text(r, "LegalMonetaryTotal", "TaxInclusiveAmount")),
        decimal(text(r, "LegalMonetaryTotal", "PayableAmount")),
        text(r, "DocumentCurrencyCode"));
  }

  private static String partyName(Element party) {
    String n = text(party, "PartyLegalEntity", "RegistrationName");
    return n != null ? n : text(party, "PartyName", "Name");
  }

  static Element child(Element e, String local) {
    if (e == null) return null;
    for (Node n = e.getFirstChild(); n != null; n = n.getNextSibling()) {
      if (n instanceof Element c && local.equals(c.getLocalName())) return c;
    }
    return null;
  }

  static String text(Element e, String... path) {
    for (String p : path) e = child(e, p);
    if (e == null) return null;
    String t = e.getTextContent().strip();
    return t.isEmpty() ? null : t;
  }

  private static LocalDate parseDate(String s, DateTimeFormatter f) {
    try { return s == null ? null : LocalDate.parse(s, f); } catch (RuntimeException e) { return null; }
  }

  private static BigDecimal decimal(String s) {
    try { return s == null ? null : new BigDecimal(s); } catch (NumberFormatException e) { return null; }
  }
}
