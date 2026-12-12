# API

Base path `/api/v1`. JSON in and out, except uploads (multipart field `files`) and downloads.
Errors are `application/problem+json` with a stable `code` (translated in the UI, see
`web/src/i18n/*.json` under `errors`) and an English `detail`.

## Authentication

Sessions use the `bw_session` cookie from `POST /auth/login`. Every request other than GET or HEAD
must send the header `X-Belegwerk-Request: 1` (CSRF protection). API keys for machine clients are
not available yet (see `docs/ROADMAP.md`).

## Endpoints

| Method and path | Permission | Purpose |
| --- | --- | --- |
| `GET /api/health` | none | Status, version, validator configuration, database |
| `GET /setup`, `POST /setup` | none (once) | First-run: owner, organisation |
| `POST /auth/login`, `POST /auth/logout` | none | Login body `{"email","password","code"?}`; with 2FA on, a missing code gives 401 `totp_required` |
| `GET /me`, `PATCH /me`, `POST /me/password` | signed in | Profile, language, password |
| `POST /me/2fa/start`, `/enable`, `/disable` | signed in | TOTP: start returns the key; enable takes `{"code"}` and returns 8 recovery codes once; disable takes `{"password","code"}` (code or recovery code) |
| `GET /me/sessions`, `DELETE /me/sessions/{id}` | signed in | Active sessions |
| `GET /invitations/{token}`, `POST /invitations/{token}/accept` | token | Join an organisation |
| `POST /public/validate` | none, rate-limited | Validate one file, nothing stored |
| `GET /sample-invoice` | none | The synthetic sample invoice JSON |
| `GET /orgs/{org}` / `PATCH` | read / settings.manage | Organisation settings |
| `GET /orgs/{org}/dashboard?days=30` | read | KPIs, activity, top rules, queues |
| `POST /orgs/{org}/validate` | validate | Validate files or ZIPs, report stored |
| `GET /orgs/{org}/reports`, `/reports/{id}` | read | Validation history |
| `GET /orgs/{org}/invoices?status=&q=` | read | Outgoing invoices |
| `POST /orgs/{org}/invoices` | invoices.write | Create draft (body: invoice JSON) |
| `POST /orgs/{org}/invoices/preview` | invoices.write | Totals and official validation of unsaved data |
| `GET`, `PUT`, `DELETE /orgs/{org}/invoices/{id}` | read / invoices.write | Draft only for PUT and DELETE |
| `POST /orgs/{org}/invoices/{id}/finalise` | invoices.write | Number, XML, PDF, official validation, archive. 422 `validation_failed` with `report` if invalid |
| `POST /orgs/{org}/invoices/{id}/status` | invoices.write | `{"status":"sent"|"paid"}` |
| `POST /orgs/{org}/invoices/{id}/duplicate`, `/credit-note` | invoices.write | New draft |
| `GET /orgs/{org}/inbox?status=&q=`, `GET /inbox/{id}` | read | Incoming invoices |
| `POST /orgs/{org}/inbox` | inbox.write | Upload XML, PDF or ZIP |
| `POST /orgs/{org}/inbox/{id}/approve`, `/reject` | inbox.decide | Reject body: `{"reason": "..."}` |
| `GET /orgs/{org}/documents?q=&direction=` | read | Archive browser |
| `GET /orgs/{org}/documents/{id}/download` | read | Original bytes, hash-checked |
| `GET /orgs/{org}/documents/{id}/view?lang=de` | read | Readable HTML (sandboxed) |
| `GET /orgs/{org}/documents/{id}/readable.pdf`, `/ubl` | read | Readable PDF; CII to UBL |
| `POST /orgs/{org}/archive/verify`, `GET /archive/checks`, `GET /archive/info` | read | Integrity |
| `GET /orgs/{org}/archive/export` | archive.export | Signed audit ZIP |
| `GET /orgs/{org}/members`, `PATCH`/`DELETE /members/{userId}` | read / members.manage | |
| `GET`/`POST /orgs/{org}/invitations`, `DELETE /invitations/{id}` | members.manage | Invite link |
| `GET`/`POST /orgs/{org}/mailboxes`, `PATCH`/`DELETE /mailboxes/{id}`, `POST /{id}/test`, `/{id}/poll` | settings.manage | IMAP |
| `GET /orgs/{org}/audit?before=` | audit.read | 100 entries per page |

## Invoice JSON

Amounts are decimal strings or numbers; they are never parsed as floating point on the server.
Seller and payment data come from the organisation settings and override anything sent.

```json
{
  "typeCode": "380",
  "issueDate": "2026-12-01",
  "dueDate": "2026-12-31",
  "deliveryDate": "2026-11-28",
  "periodStart": null, "periodEnd": null,
  "currency": "EUR",
  "buyerReference": "04011000-12345-03",
  "orderReference": "PO-4711",
  "precedingInvoice": null,
  "paymentTerms": "Zahlbar innerhalb von 30 Tagen ohne Abzug.",
  "note": "…",
  "buyer": { "name": "Kunde Handels AG", "street": "Hauptstraße 5", "zip": "80331", "city": "München",
             "country": "DE", "vatId": null, "email": "einkauf@kunde.invalid" },
  "lines": [
    { "name": "Beratung", "quantity": "8", "unit": "HUR", "unitPrice": "120.00",
      "vatCategory": "S", "vatRate": "19", "exemptionReason": null }
  ]
}
```

- `typeCode`: 380 invoice, 381 credit note, 384 corrected invoice.
- `unit`: UN/ECE Rec. 20 code (C62 piece, HUR hour, DAY, MON, KGM, MTR, LTR, LS lump sum).
- `vatCategory`: UNTDID 5305 (S, Z, E, AE, K, G, O). Categories other than S and Z need `exemptionReason`.
- Required to finalise: `issueDate`, buyer `name`, at least one line with `name`, `quantity`,
  `unitPrice` and `vatRate`, and either `dueDate` or `paymentTerms` (the organisation's defaults
  fill both). XRechnung additionally requires `buyerReference`, the buyer `email`, and complete
  seller data; the official validator reports anything missing.

The CLI (`belegwerk create`) takes the same JSON with `seller` and `payment` included; see
`server/src/main/resources/sample-invoice.json`.

## Validation report

```json
{ "verdict": "valid|invalid|not_einvoice|unsupported", "fileName": "…", "container": "xml|pdf",
  "syntax": "UBL|CII", "profile": "XRechnung 3.0", "engine": "KoSIT validator 1.6.3, …",
  "sha256": "…", "summary": { "number": "…", "issueDate": "…", "sellerName": "…", "grossAmount": 1817.48, "currency": "EUR" },
  "issues": [ { "severity": "error|warning|info", "part": "xml|pdfa", "ruleId": "BR-DE-15",
                "location": "/…", "line": null, "message": "official rule text" } ] }
```
