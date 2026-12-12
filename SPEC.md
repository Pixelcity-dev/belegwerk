# Belegwerk: product specification

Belegwerk by Pixelcity is an open-source (AGPL-3.0) engine for German and EU electronic invoices
(XRechnung, ZUGFeRD / Factur-X). It validates, creates, receives and archives e-invoices, and runs
self-hosted with `docker compose up`.

This file is the scope for the current release. The original brief described a much larger product.
Everything from it that is not listed here is in `docs/ROADMAP.md` under "Deferred" with a reason
(ADR 0002).

## Principles

- The official **KoSIT validator** with the official XRechnung configuration decides validity.
  Belegwerk never replaces its verdict with its own rules.
- Originals are stored unchanged, content-addressed, and recorded in a hash-chained ledger.
- Nothing leaves the instance: no trackers, no CDNs, no telemetry.
- No legal claims: "designed to support GoBD-conformant archiving", never "GoBD-certified".
- UI in German (default, formal "Sie") and English.

## Users and roles

Roles per organisation: `owner`, `admin`, `member`, `viewer`, `auditor`. Matrix in `docs/PERMISSIONS.md`.

## Release scope

| ID | Capability |
| --- | --- |
| V1 | Upload XML or PDF (drag and drop, API). Detect syntax (UBL, CII) and profile (XRechnung 3.0, ZUGFeRD MINIMUM / BASIC-WL / BASIC / EN 16931 / EXTENDED). |
| V2 | Structured report: verdict, format, profile, validator versions, issues with severity, rule ID, location, official rule text. |
| V3 | ZUGFeRD MINIMUM and BASIC-WL reported as "not a valid e-invoice for B2B". |
| V4 | Batch validation of several files or a ZIP. |
| V6 | Validation history per organisation. |
| V7 | Public validator page (`/pruefen` logged out): in memory only, rate-limited, size-capped, can be disabled. |
| V8 | Setting: treat warnings as errors. |
| C1 | JSON to XRechnung CII, XRechnung UBL and ZUGFeRD PDF/A-3 (EN 16931 profile). |
| C2 | Web editor: seller (from organisation settings), buyer, lines, VAT categories, payment, buyer reference / Leitweg-ID, order reference, delivery date, notes. |
| C3 | Live totals computed by the same code that writes the XML; blocking official validation before finalising. |
| C4 | Draft, finalised (immutable), sent, paid; credit note (381) linked to the original; duplicate. |
| C5 | Gap-free, race-safe number sequences per organisation and year with a pattern. |
| R1 | Readable view (official XRechnung visualisation) of any e-invoice, HTML and PDF. |
| R2 | Convert CII to UBL. |
| R4 | Download original, XML and readable PDF. |
| I2 | Parse uploads and mail attachments: XML, ZUGFeRD PDF, plain PDF (flagged "not an e-invoice"), ZIP. |
| I1 | IMAP mailboxes per organisation (password encrypted at rest), polled by the server. |
| I3 | Every received file is validated and archived. |
| I4 | De-duplication by file hash and by (supplier, number, date, amount). |
| I5 | Inbox with statuses received, valid, invalid, in review, approved, rejected. |
| I6 | Approve or reject with reason; optional four-eyes rule. |
| A1 | Content-addressed, write-once filesystem archive, SHA-256 verified on read. |
| A2 | Hash-chained ledger; verify on demand and daily. |
| A3 | Retention years per organisation (default 8, "please confirm with your tax adviser"). Nothing is deletable in this release. |
| A4 | Archive browser with search and download. |
| A5 | Audit export ZIP: documents, manifest (JSON, CSV), checksums, Ed25519-signed summary; verifiable with the CLI. |
| P1 | REST API under `/api/v1`, problem+json errors, request size limits. |
| P4 | CLI in the same jar: `validate`, `create`, `convert`, `verify-export`, `doctor`. |
| P9 | Hash-chained audit log, read-only. |
| P10 | First-run setup: owner account, organisation, sample invoice validated live. |

## Architecture

One Java 25 service (Javalin, PostgreSQL 16 via JDBC and Flyway) with the KoSIT validator and
Mustangproject in-process; a React dashboard served by the same service; Caddy in front for TLS.
See ADR 0001.
