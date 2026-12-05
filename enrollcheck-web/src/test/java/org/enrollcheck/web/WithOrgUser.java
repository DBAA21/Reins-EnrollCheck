package org.enrollcheck.web;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.enrollcheck.core.store.UserStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.test.context.support.WithSecurityContext;
import org.springframework.security.test.context.support.WithSecurityContextFactory;

/**
 * Runs a test as a seeded user of the test organization (application-test.yml), with a real {@link SignedInUser}, so
 * org-scoped controllers see its organization (TI-02). Default: {@code dana@example.org}, Staff.
 */
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.TYPE, ElementType.METHOD})
@WithSecurityContext(factory = WithOrgUser.Factory.class)
public @interface WithOrgUser {

  String value() default "dana@example.org";

  final class Factory implements WithSecurityContextFactory<WithOrgUser> {

    @Autowired private UserStore users;

    @Override
    public SecurityContext createSecurityContext(WithOrgUser annotation) {
      var account = users.findByEmail(annotation.value())
          .orElseThrow(() -> new IllegalStateException("no seeded user " + annotation.value()));
      var principal = new SignedInUser(account);
      principal.eraseCredentials();
      SecurityContext context = SecurityContextHolder.createEmptyContext();
      context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null,
          principal.getAuthorities()));
      return context;
    }
  }
}
