# Permissions

Roles per organisation. The API enforces this matrix (`server/.../auth/Auth.java`); the UI hides or
disables what a role cannot do. `PermissionsDocTest` fails if this table and the code differ.

| Permission | owner | admin | member | viewer | auditor |
| --- | --- | --- | --- | --- | --- |
| `read` | yes | yes | yes | yes | yes |
| `validate` | yes | yes | yes | yes | yes |
| `invoices.write` | yes | yes | yes | no | no |
| `inbox.write` | yes | yes | yes | no | no |
| `inbox.decide` | yes | yes | yes | no | no |
| `settings.manage` | yes | yes | no | no | no |
| `members.manage` | yes | yes | no | no | no |
| `archive.export` | yes | yes | no | no | yes |
| `audit.read` | yes | yes | no | no | yes |

Notes:

- `read` covers invoices, inbox, archive browser, validation history and the dashboard.
- Only an owner can grant or remove the owner role. An organisation always keeps at least one owner.
- Changing a member's role signs that member out everywhere (session rotation).
- With the four-eyes rule on, an incoming invoice needs approvals from two different people with `inbox.decide`.
