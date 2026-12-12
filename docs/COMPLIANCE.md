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

| Statement | Status |
| --- | --- |
| Since 1 Jan 2025 all domestic B2B companies must be able to receive e-invoices (Wachstumschancengesetz, § 14 UStG) | to verify (BMF) |
| From 1 Jan 2027 issuing is mandatory above EUR 800,000 prior-year turnover | to verify (BMF) |
| From 1 Jan 2028 issuing is mandatory for all domestic B2B companies | to verify (BMF) |
| Invoice retention 8 years from the end of the calendar year | to verify; configurable per organisation |
| ZUGFeRD 2.4 / Factur-X 1.08 current since 15 Jan 2026 | to verify (FeRD) |
| XRechnung 4.0 final expected spring 2027 | to verify (KoSIT); not supported yet |

## What Belegwerk claims and does not claim

- Claims: validation results come from the official KoSIT validator for every profile it has a
  scenario for. ZUGFeRD BASIC and EXTENDED are checked with Mustangproject, and the report says so.
- Claims: archived files are stored unchanged and any change is detected by the ledger check.
- Does not claim: GoBD certification, legal guarantees, tax advice, a Peppol access point.
