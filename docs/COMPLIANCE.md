# Compliance notes

Belegwerk is designed to support GoBD-conformant archiving. It is not certified, and nothing here
is tax or legal advice. Please confirm all dates and retention rules with your tax adviser.

## Standards and versions in use

| Item | Version | Source | Checked |
| --- | --- | --- | --- |
| KoSIT validator | 1.6.3 | https://github.com/itplr-kosit/validator/releases | 2026-12-12 |
| XRechnung validator configuration | 3.0.2, release 2026-08-31 | https://github.com/itplr-kosit/validator-configuration-xrechnung/releases | 2026-12-12 |
| XRechnung test suite | 3.0.2, release 2026-08-31 | https://github.com/itplr-kosit/xrechnung-testsuite/releases | 2026-12-12 |
| Mustangproject (ZUGFeRD read/write, PDF/A via veraPDF) | 2.27.0 | https://www.mustangproject.org | 2026-12-12 |
| EN 16931 | 2017 | via the KoSIT configuration | 2026-12-12 |

## Dates shown in the product (to verify against official sources before release)

Checked on 2026-12-14 against press and trade sources (IHK, DIHK, ZDH, FeRD, Bundestag lobbying register). Re-check against the BMF and the law text before the release.

| Statement | Status |
| --- | --- |
| Since 1 Jan 2025 all domestic companies must be able to receive e-invoices (Wachstumschancengesetz, § 14 UStG) | confirmed 2026-12-14 (IHK, DIHK); BMF letter of 15 Oct 2024 |
| From 1 Jan 2027 issuing is mandatory for domestic B2B above EUR 800,000 prior-year turnover; up to that amount, paper or PDF remains allowed until 31 Dec 2027 | confirmed 2026-12-14 (IHK, DIHK). Open: the ZDH asks to move this to 1 Jan 2028. In July 2026 it was not decided; recheck before release |
| From 1 Jan 2028 issuing is mandatory for all domestic B2B companies | confirmed 2026-12-14 (IHK, DIHK); subject to the same open proposal as above |
| Invoice retention 8 years from the end of the calendar year for bookkeeping vouchers and invoices (§ 147 AO, § 14b UStG, since 1 Jan 2025). Some institutions such as banks and insurers keep 10 years | confirmed 2026-12-14 (IHK, EY, Haufe). Configurable per organisation |
| ZUGFeRD 2.5.2 / Factur-X 1.09.2 effective 1 Sep 2026. Earlier 2.4 / 1.08 applied from 15 Jan 2026 | confirmed 2026-12-14 (FeRD, FNFE-MPE press release of 10 June 2026 and 4 Aug 2026). Open: whether Mustangproject 2.27.0 produces 2.5.2 output; not checked |
| XRechnung 4.0 final expected spring 2027 | to verify (KoSIT); not searched yet; not supported |

## What Belegwerk claims and does not claim

- Claims: validation results come from the official KoSIT validator for every profile it has a
  scenario for. ZUGFeRD BASIC and EXTENDED are checked with Mustangproject, and the report says so.
- Claims: archived files are stored unchanged and any change is detected by the ledger check.
- Does not claim: GoBD certification, legal guarantees, tax advice, a Peppol access point.
