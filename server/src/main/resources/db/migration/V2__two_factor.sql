-- SPDX-License-Identifier: AGPL-3.0-only
-- TOTP two-factor authentication. The secret is encrypted with the instance master key; recovery
-- codes are stored as SHA-256 hashes and removed when used.
alter table users
  add column totp_secret_enc bytea,
  add column totp_enabled boolean not null default false,
  add column totp_last_step bigint not null default 0,
  add column recovery_codes jsonb not null default '[]';
