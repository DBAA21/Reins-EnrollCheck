package org.enrollcheck.web;

import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * UI-13, D15 (b): local accounts with two roles. Passwords are stored as bcrypt hashes in configuration
 * ({@code enrollcheck.web.accounts}); the shipped ones are demo accounts for localhost only.
 */
@ConfigurationProperties("enrollcheck.web")
public record Accounts(List<Account> accounts) {

  public enum Role {
    STAFF,
    ADMIN
  }

  public record Account(String name, Role role, String passwordHash) {}

  public Accounts {
    accounts = accounts == null ? List.of() : List.copyOf(accounts);
  }
}
