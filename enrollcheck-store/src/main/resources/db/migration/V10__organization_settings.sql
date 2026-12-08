-- M5 Settings screen, DR-17 (line S): each organization's own settings, as columns beside its name. All nullable
-- (expand only): a row from before this migration has none, and the app shows defaults for them (the sender name is
-- the organization's name, no escalation contact, the platform default time zone). A new organization gets the
-- platform default zone written at creation (ENROLLCHECK_DEFAULT_TIME_ZONE), so changing that variable later moves no
-- existing organization. time_zone is an IANA region id such as America/New_York, or UTC; the app checks it.
-- settings_updated_by is the user who last saved the settings. It has no foreign key on purpose: users already
-- reference organizations, and a key back would tie the two together and block removing an organization (DR-16).

alter table organizations
  add column email_sender_name         text,
  add column escalation_contact_name   text,
  add column escalation_contact_email  text,
  add column time_zone                 text,
  add column settings_updated_at       timestamptz,
  add column settings_updated_by       uuid;
