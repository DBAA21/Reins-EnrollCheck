package org.enrollcheck.core.store;

/** The three roles (requirements section 1, D15). */
public enum Role {
  /** Creates organizations and their first admin; belongs to no organization and reads no packet data (TI-07). */
  PLATFORM_ADMIN,
  /** Manages one organization's users and settings; can do everything staff do. */
  ORG_ADMIN,
  /** Uploads packets, reads findings, approves or rejects emails. */
  STAFF
}
