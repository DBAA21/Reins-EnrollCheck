package org.enrollcheck.web;

import java.security.Principal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Organization;
import org.enrollcheck.core.store.OrganizationSettings;
import org.enrollcheck.core.store.OrganizationStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The Settings screen's API (requirements section 5, DR-17, DESIGN.md pattern l): {@code GET} and {@code PUT
 * /api/admin/settings}, Org admin only (AC-04, SecurityConfig), always the signed-in user's own organization (TI-02;
 * an organization id in the body is ignored). Unsaved values come back as their defaults: the sender name is the
 * organization's name, no escalation contact is {@code {"name":"","email":""}}, and the zone is the platform default.
 * Once saved, a sender name no longer follows later renames. A save is one store call (name and settings together);
 * the last save wins. It is logged with the names of the fields that changed, never their values.
 */
@RestController
@RequestMapping("/api/admin/settings")
public class SettingsController {

  private static final Logger log = LoggerFactory.getLogger(SettingsController.class);

  public record Contact(String name, String email) {}

  /** As agreed with the frontend (types.ts OrgSettings). */
  public record Settings(String organizationName, String emailSenderName, Contact escalationContact,
      String timeZone) {}

  static final int MAX_NAME = 120;
  static final int MAX_SENDER = 100;
  static final int MAX_CONTACT_NAME = 100;
  static final int MAX_EMAIL = 254;
  private static final Pattern EMAIL = Pattern.compile("[^@\\s]+@[^@\\s]+\\.[^@\\s]+");

  static final String FILL_IN = "Fill in the settings form.";
  static final String DUPLICATE = "Another organization already uses this name. Choose a different one.";

  private final OrganizationStore orgs;
  private final OrgTime time;
  private final java.time.Clock clock;

  public SettingsController(OrganizationStore orgs, OrgTime time, java.time.Clock clock) {
    this.orgs = orgs;
    this.time = time;
    this.clock = clock;
  }

  @GetMapping
  public Settings get(Principal principal) {
    OrgId orgId = CurrentOrg.of(principal);
    return view(organization(orgId), stored(orgId));
  }

  @PutMapping
  public Settings save(@RequestBody(required = false) Settings body, Principal principal) {
    OrgId orgId = CurrentOrg.of(principal);
    var user = CurrentOrg.user(principal);
    Settings next = check(body);
    Settings before = view(organization(orgId), stored(orgId));
    var saved = new OrganizationSettings(next.emailSenderName(), blankToNull(next.escalationContact().name()),
        blankToNull(next.escalationContact().email()), next.timeZone(), clock.instant(), user.userId());
    try {
      if (!orgs.saveSettings(orgId, next.organizationName(), saved)) {
        throw new IllegalStateException("no organization " + orgId);
      }
    } catch (OrganizationStore.DuplicateNameException e) {
      throw new ConflictException(DUPLICATE);
    }
    // DR-07: field names only; the orgId is in the log context. No names, emails or zones.
    log.info("Organization settings saved by user {}; changed: {}", user.userId(), changed(before, next));
    return next;
  }

  private Organization organization(OrgId orgId) {
    return orgs.find(orgId).orElseThrow(() -> new IllegalStateException("no organization " + orgId));
  }

  private OrganizationSettings stored(OrgId orgId) {
    return orgs.settings(orgId).orElseThrow(() -> new IllegalStateException("no organization " + orgId));
  }

  private Settings view(Organization org, OrganizationSettings s) {
    return new Settings(org.name(), s.emailSenderName() == null ? org.name() : s.emailSenderName(),
        new Contact(nullToBlank(s.escalationContactName()), nullToBlank(s.escalationContactEmail())),
        time.zoneOf(s).getId());
  }

  /** Every problem, in the form's order (the page shows the first one). */
  static Settings check(Settings body) {
    if (body == null || body.escalationContact() == null) {
      throw new InvalidInputException(List.of(FILL_IN));
    }
    String name = strip(body.organizationName());
    String sender = strip(body.emailSenderName());
    String contactName = strip(body.escalationContact().name());
    String contactEmail = strip(body.escalationContact().email());
    String zone = body.timeZone() == null ? "" : body.timeZone().strip();
    List<String> problems = new ArrayList<>();
    if (name.isEmpty()) {
      problems.add("Enter the organization's name.");
    } else if (name.length() > MAX_NAME || hasControl(name)) {
      problems.add("Use one line of at most " + MAX_NAME + " characters for the organization's name.");
    }
    if (sender.isEmpty()) {
      problems.add("Enter a sender name.");
    } else if (sender.length() > MAX_SENDER || hasControl(sender)) {
      problems.add("Use one line of at most " + MAX_SENDER + " characters for the sender name.");
    }
    if (contactName.length() > MAX_CONTACT_NAME || hasControl(contactName)) {
      problems.add("Use one line of at most " + MAX_CONTACT_NAME + " characters for the escalation contact's name.");
    }
    if (!contactEmail.isEmpty() && (contactEmail.length() > MAX_EMAIL || !EMAIL.matcher(contactEmail).matches())) {
      problems.add("Enter an email address like name@example.org.");
    } else if (contactEmail.isEmpty() && !contactName.isEmpty()) {
      problems.add("Enter the escalation contact's email, or clear the name.");
    }
    if (!TimeZones.allowed(zone)) {
      problems.add("Choose a time zone from the list.");
    }
    if (!problems.isEmpty()) {
      throw new InvalidInputException(problems);
    }
    return new Settings(name, sender, new Contact(contactName, contactEmail), zone);
  }

  private static List<String> changed(Settings before, Settings after) {
    List<String> out = new ArrayList<>();
    if (!before.organizationName().equals(after.organizationName())) {
      out.add("organizationName");
    }
    if (!before.emailSenderName().equals(after.emailSenderName())) {
      out.add("emailSenderName");
    }
    if (!Objects.equals(before.escalationContact(), after.escalationContact())) {
      out.add("escalationContact");
    }
    if (!before.timeZone().equals(after.timeZone())) {
      out.add("timeZone");
    }
    return out;
  }

  private static boolean hasControl(String s) {
    return s.chars().anyMatch(Character::isISOControl);
  }

  private static String strip(String s) {
    return s == null ? "" : s.strip();
  }

  private static String blankToNull(String s) {
    return s == null || s.isEmpty() ? null : s;
  }

  private static String nullToBlank(String s) {
    return s == null ? "" : s;
  }
}
