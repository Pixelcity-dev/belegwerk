# Belegwerk: user guide

## Getting started

On first access, Belegwerk walks you through setup: account and organisation, company details, and
a check. In the last step it creates a sample invoice with your details and checks it with the
official KoSIT validator. Once it is valid, you can issue invoices.

## Overview

The overview shows issued and received invoices, the validation error rate and the number of
archived documents for the chosen period, plus the most frequent errors, invoices waiting for
review, your drafts and the system status. Every chart can be shown as a table.

## Issuing invoices (Outgoing)

1. **New invoice**: enter the customer, invoice details and line items. Seller and bank details come
   from the company settings.
2. On the right you see the totals (rounded per EN 16931) and the official validation result while
   you type.
3. **Save draft**, then **Finalise**. Belegwerk assigns the next number, creates XRechnung (XML) and
   ZUGFeRD (PDF/A-3), checks both and archives them. If a file fails, nothing is finalised and no
   number is used.
4. Finalised invoices are immutable. You can mark them as sent or paid, duplicate them, or create a
   **credit note**. A credit note for the full amount cancels the original invoice.

For public-sector customers, enter the Leitweg-ID as the buyer reference.

## Receiving invoices (Incoming)

- Upload XML, PDF or ZIP files, or set up an IMAP mailbox under **Settings → Mailboxes**. Belegwerk
  fetches unread messages and takes their attachments.
- Every file is validated and archived unchanged. Identical files are taken only once; invoices with
  the same number, date, amount and supplier are flagged as "possible duplicate".
- A PDF without embedded invoice data is not an e-invoice. Ask the sender for an XRechnung or a
  ZUGFeRD file with profile EN 16931 or higher.
- **Approve** or **Reject** (with a reason). With the four-eyes principle
  (Settings → Invoices and validation), an approval needs two different people.

## Validate

Under **Validate** you can check any files or ZIP archives. The report shows the format, profile,
the validator used, and each finding with its rule ID (for example `BR-DE-15`). Only the report is
stored, not the file. Without signing in, `/pruefen` checks single files without storing them.

## Archive

All originals are stored once, unchanged, and recorded in a hash chain. **Verify integrity**
recomputes all checksums and the chain; this also runs automatically every day. The **auditor
export** contains all files, an index (JSON, CSV), checksums and a signed summary. Verify it with
`belegwerk verify-export file.zip` and compare the key shown with the signing key under **Archive**.

In this version archived documents are never deleted.

## Administration (operators only)

The operator sees **Administration** in the sidebar: instance health, all users (unlock, reset two-factor) and all organisations with usage and integrity check. All actions are in the audit log.

## Audit log

Every security-relevant or data-changing action is recorded with person, time and IP address. Each
entry contains the hash of the previous one, so any change would break the chain.

## Settings

| Section | Content |
| --- | --- |
| Profile | Name, language, reduce motion, password, two-factor authentication (authenticator app, 8 recovery codes shown once), active sessions |
| Company | Seller details, IBAN (check digits are verified) |
| Invoices and validation | Payment terms, number sequence (`{YYYY}`, `{YY}`, `{NNNN}`), XML syntax (CII or UBL), warnings as errors, four-eyes principle |
| Members | Change roles, remove, invite by link (valid for 7 days) |
| Mailboxes | Create, test, fetch, pause and delete IMAP mailboxes |
| Plan | Edition (community or cloud) and usage against the limits: members, invoices per month, mailboxes. Limits only stop new items, never access to your data. |
| Archive | Retention period (default 8 years; please confirm with your tax adviser) |

Roles: owners and administrators manage everything; members create, validate and approve; viewers
read; auditors see the archive and audit log and may export. Details: `docs/PERMISSIONS.md`.
