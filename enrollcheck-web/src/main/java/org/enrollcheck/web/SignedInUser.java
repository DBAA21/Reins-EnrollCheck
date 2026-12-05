package org.enrollcheck.web;

import java.io.Serial;
import java.io.Serializable;
import java.security.Principal;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.store.Role;
import org.enrollcheck.core.store.UserAccount;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.CredentialsContainer;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;

/**
 * The person behind a request (AC-01). The session keeps this principal, so it must be serializable for Spring Session
 * JDBC (DR-03), and it drops the password hash once sign-in has checked it. Its organization is the only source of
 * the {@link OrgId} that org-scoped stores receive (TI-02).
 */
public final class SignedInUser implements UserDetails, CredentialsContainer, Serializable {

  @Serial private static final long serialVersionUID = 1L;

  private final UUID userId;
  private final UUID orgId;
  private final String name;
  private final String email;
  private final Role role;
  private final boolean active;
  private String passwordHash;

  SignedInUser(UserAccount u) {
    this.userId = u.userId();
    this.orgId = u.orgId() == null ? null : u.orgId().value();
    this.name = u.name();
    this.email = u.email();
    this.role = u.role();
    this.active = u.active();
    this.passwordHash = u.passwordHash();
  }

  public UUID userId() {
    return userId;
  }

  /** Empty for a platform admin, who belongs to no organization. */
  public Optional<OrgId> orgId() {
    return Optional.ofNullable(orgId).map(OrgId::new);
  }

  public String name() {
    return name;
  }

  public String email() {
    return email;
  }

  public Role role() {
    return role;
  }

  @Override
  public Collection<? extends GrantedAuthority> getAuthorities() {
    return List.of(new SimpleGrantedAuthority("ROLE_" + role.name()));
  }

  @Override
  public String getPassword() {
    return passwordHash;
  }

  /** Spring Security's user name is the email, which is what people sign in with. */
  @Override
  public String getUsername() {
    return email;
  }

  @Override
  public boolean isEnabled() {
    return active;
  }

  @Override
  public void eraseCredentials() {
    passwordHash = null;
  }

  /**
   * The signed-in person's name: who every decision and mark is recorded under (FR-16, UI-08). Tests that use a mock
   * user fall back to its user name.
   */
  public static String nameOf(Principal principal) {
    if (principal instanceof Authentication a && a.getPrincipal() instanceof SignedInUser u) {
      return u.name();
    }
    return principal.getName();
  }

  /** The signed-in user, when the request has one of ours. */
  public static Optional<SignedInUser> of(Principal principal) {
    if (principal instanceof Authentication a && a.getPrincipal() instanceof SignedInUser u) {
      return Optional.of(u);
    }
    return Optional.empty();
  }
}
