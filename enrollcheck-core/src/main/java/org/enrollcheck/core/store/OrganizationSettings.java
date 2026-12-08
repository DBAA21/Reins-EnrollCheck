package org.enrollcheck.core.store;

import java.time.Instant;
import java.util.UUID;

/**
 * An organization's own settings (M5 Settings screen, DR-17), as stored. Every field may be null: a value the Org admin
 * never saved, which the app shows as its default (the sender name is the organization's name, no escalation contact,
 * the platform default time zone). {@code timeZone} is an IANA region id or {@code UTC}, checked by the web tier before
 * it is saved. {@code updatedAt} and {@code updatedBy} name the last save and the user who made it.
 */
public record OrganizationSettings(
    String emailSenderName,
    String escalationContactName,
    String escalationContactEmail,
    String timeZone,
    Instant updatedAt,
    UUID updatedBy) {

  /** Nothing saved yet. */
  public static final OrganizationSettings NONE = new OrganizationSettings(null, null, null, null, null, null);

  /** Only a time zone: what a new organization starts with (the platform default, written at creation). */
  public static OrganizationSettings zoneOnly(String timeZone) {
    return new OrganizationSettings(null, null, null, timeZone, null, null);
  }
}
