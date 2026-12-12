-- SPDX-License-Identifier: AGPL-3.0-only
-- Instance-wide outgoing mail server (SMTP), configured by operators under Verwaltung so Belegwerk can
-- email invoices to customers directly. Singleton row (id is always true, enforced by the check
-- constraint); the password is encrypted with the instance master key, the same as mailbox passwords.
create table smtp_settings (
  id              boolean primary key default true check (id),
  enabled         boolean not null default false,
  host            text,
  port            int not null default 587,
  encryption      text not null default 'starttls' check (encryption in ('none', 'starttls', 'tls')),
  username        text,
  password_enc    bytea,
  from_email      text,
  from_name       text,
  last_test_at    timestamptz,
  last_test_ok    boolean,
  last_test_error text,
  updated_at      timestamptz not null default now()
);
insert into smtp_settings (id) values (true);
