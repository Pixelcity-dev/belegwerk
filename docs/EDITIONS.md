# Editions: open source and cloud

Belegwerk is open core. The code in this repository is AGPL-3.0-only and complete for the core job.
The hosted cloud by Pixelcity adds paid features from a **separate, proprietary module** and has no
limits.

## What is free (this repository)

Validation, invoice creation (XRechnung, ZUGFeRD), inbox with IMAP, approval, the archive with its
integrity check and signed export, the audit log, two-factor login, German and English UI.
These are what the 2027/2028 e-invoicing obligations need, so they are never limited to force an upgrade.

## Community limits

Set in `server/.../edition/Edition.java` (`COMMUNITY`); these values are proposals, change them there.

| Limit | Community | Cloud |
| --- | --- | --- |
| Members per organisation (including pending invitations) | 3 | unlimited |
| Invoices finalised per calendar month | 50 | unlimited |
| Mailboxes | 1 | unlimited |
| Organisations | 1 (not enforced yet: nothing creates a second one) | unlimited |

Limits only stop creating new items (HTTP 402, code `limit_reached`). They never block reading,
validating, downloading, exporting, or the archive integrity check, so a downgrade cannot lock
anyone out of their data. Usage is shown under **Einstellungen → Plan**.

## Upgrade notice

Community installations show a one-line "Upgrade to Cloud" link in the sidebar footer and a card under
**Einstellungen → Plan** (no popups, no banners). Both appear only when `BELEGWERK_UPGRADE_URL` is set,
so self-hosters see nothing until the official images set it. The card text lists only what the cloud
really offers today: no limits, hosting in Germany with backups and updates, support. Add paid
features to it once they exist, and have the wording reviewed.

## Instance administration

Operators (the account created in setup) get **Verwaltung** in the sidebar: instance health, all
users (unlock, reset 2FA with sign-out everywhere) and all organisations (usage, integrity check).
Actions are written to the audit log. Users cannot be deleted from the interface.

## Paid-only features (private module, not built yet)

API keys and webhooks, DATEV export, analytics and the readiness view. They are deliberately **not**
in this repository. Hosting in Germany, automatic backups, updates and support are services, not code.

## How the cloud module plugs in

1. The private repository depends on the Belegwerk jar and implements
   `dev.pixelcity.belegwerk.edition.EditionProvider`, returning an `Edition` with `null` limits.
2. It registers the class in `META-INF/services/dev.pixelcity.belegwerk.edition.EditionProvider`.
3. The jar goes into `/opt/belegwerk/ext/` of the image (the entrypoint puts that folder on the
   classpath), for example `docker run -v cloud.jar:/opt/belegwerk/ext/cloud.jar:ro belegwerk`.

A local example is kept outside this repository, as the private project would be: `../bw-cloud`
(`./up.sh` builds `cloud.jar` and starts a separate instance at http://localhost:8081 with its own
database). It contains only the no-limits edition; no paid features exist yet.

Verified on 2026-12-12 with a stand-in module: the instance started as "cloud edition" with no limits.
The extension point covers editions only. Paid features that need HTTP routes will need an
additional interface in the core (they need the session and permission helpers) before the private
module can add them; that is the next step when the first paid feature is built.

## Licensing notes (please have a lawyer confirm)

- You can keep paid code proprietary because you hold the copyright. To accept outside contributions
  to the core and still sell a cloud edition, you need a Contributor License Agreement (CLA).
- AGPL-3.0 section 13 applies to your own cloud: if you modify the AGPL part, your users can ask for
  that source. The private module is separate code under your own terms.
- A limit in AGPL code can be removed by anyone who forks it. The protection is that paid features and
  hosting are not in the repository, not the check itself.
- Once a version is published under AGPL, its features stay open. Decide what is paid before the
  first public release.
