package org.enrollcheck.web;

import java.time.Clock;
import javax.sql.DataSource;
import org.enrollcheck.core.store.InMemoryOrganizationStore;
import org.enrollcheck.core.store.InMemoryUserStore;
import org.enrollcheck.core.store.OrganizationStore;
import org.enrollcheck.core.store.UserStore;
import org.enrollcheck.store.PgDatabase;
import org.enrollcheck.store.PgOrganizationStore;
import org.enrollcheck.store.PgUserStore;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/**
 * Which stores the app uses (DS-03): {@code enrollcheck.web.store=postgres} (the local and prod profiles) or {@code
 * memory} (the test profile, so unit tests need no database). Only this class names a store implementation; the rest
 * of the web app sees the core interfaces (TI-01).
 */
@Configuration
public class StoreConfig {

  @Bean
  Clock clock() {
    return Clock.systemUTC();
  }

  /** DS-07, TI-03: uploads under {@code <data-dir>/<orgId>/}, the same root as {@code ENROLLCHECK_DATA_DIR}. */
  @Bean
  org.enrollcheck.core.files.FileStore fileStore(WebSettings web) {
    return new org.enrollcheck.core.files.LocalFileStore(web.dataDir());
  }

  @Configuration
  @ConditionalOnProperty(name = "enrollcheck.web.store", havingValue = "postgres")
  static class Postgres {

    /** Settings only from environment variables (DR-01); the prod profile checks them all first. */
    @Bean(destroyMethod = "close")
    PgDatabase database(Environment env) {
      return PgDatabase.start(PgDatabase.Settings.fromEnv(new EnvironmentMap(env)));
    }

    /** Also the DataSource that Spring Session JDBC finds (DR-03). */
    @Bean
    DataSource dataSource(PgDatabase db) {
      return db.dataSource();
    }

    @Bean
    OrganizationStore organizationStore(PgDatabase db, Clock clock) {
      return new PgOrganizationStore(db.dataSource(), clock);
    }

    @Bean
    UserStore userStore(PgDatabase db) {
      return new PgUserStore(db.dataSource());
    }

    /** Packets, reviews, the audit log (insert-only, DS-02) and the outbox. */
    @Bean
    org.enrollcheck.store.PgPacketData packetData(PgDatabase db) {
      return new org.enrollcheck.store.PgPacketData(db.dataSource());
    }

    /** KL-01, KL-02: an organization's policy documents, for the org-scoped KnowledgeRepository. */
    @Bean
    org.enrollcheck.core.store.PolicyStore policyStore(PgDatabase db) {
      return new org.enrollcheck.store.PgPolicyStore(db.dataSource());
    }

    /** KL-04, KL-05: an organization's requirement changes, for the org-scoped RequirementRepository. */
    @Bean
    org.enrollcheck.core.store.RequirementStore requirementStore(PgDatabase db, Clock clock) {
      return new org.enrollcheck.store.PgRequirementStore(db.dataSource(), clock);
    }

    /** DR-12: the indexing queue across organizations, for the policy indexer only (review finding 11). */
    @Bean
    org.enrollcheck.core.store.PolicyJobs policyJobs(PgDatabase db) {
      return new org.enrollcheck.store.PgPolicyJobs(db.dataSource());
    }

    /** DR-15: usage counts from the audit log (the org_usage_monthly view). */
    @Bean
    org.enrollcheck.core.store.UsageStore usageStore(PgDatabase db) {
      return new org.enrollcheck.store.PgUsageStore(db.dataSource());
    }

    /** DR-14: sign-in attempts, by pseudonymous keys only. */
    @Bean
    org.enrollcheck.core.store.SignInAttemptStore signInAttemptStore(PgDatabase db) {
      return new org.enrollcheck.store.PgSignInAttemptStore(db.dataSource());
    }

    /** DR-11: approval requests, changed together with their audit events on the same pool. */
    @Bean
    org.enrollcheck.core.approval.ApprovalStore approvalStore(PgDatabase db) {
      return new org.enrollcheck.store.PgApprovalStore(db.dataSource());
    }

    /** Organizations' own model connections (LM-03). */
    @Bean
    org.enrollcheck.core.store.ModelConnectionStore modelConnectionStore(PgDatabase db) {
      return new org.enrollcheck.store.PgModelConnectionStore(db.dataSource());
    }

    /** DR-16: deleting an organization (its job queue and the guarded delete function). */
    @Bean
    org.enrollcheck.core.offboarding.OffboardingStore offboardingStore(PgDatabase db) {
      return new org.enrollcheck.store.PgOffboardingStore(db.dataSource());
    }
  }

  @Configuration
  @ConditionalOnProperty(name = "enrollcheck.web.store", havingValue = "memory", matchIfMissing = true)
  static class Memory {

    @Bean
    InMemoryUserStore userStore() {
      return new InMemoryUserStore();
    }

    @Bean
    InMemoryOrganizationStore organizationStore(Clock clock, InMemoryUserStore users) {
      return new InMemoryOrganizationStore(clock, users);
    }

    @Bean
    org.enrollcheck.core.store.InMemoryPacketData packetData() {
      return new org.enrollcheck.core.store.InMemoryPacketData();
    }

    /** Policy documents and the indexing queue in one in-memory object (it is both PolicyStore and PolicyJobs). */
    @Bean
    org.enrollcheck.core.store.InMemoryPolicyData policyData() {
      return new org.enrollcheck.core.store.InMemoryPolicyData();
    }

    /** Requirement changes on the policy data's monitor, so saving one and removing its policy exclude each other. */
    @Bean
    org.enrollcheck.core.store.InMemoryRequirementData requirementData(
        org.enrollcheck.core.store.InMemoryPolicyData policyData, Clock clock) {
      return new org.enrollcheck.core.store.InMemoryRequirementData(policyData, clock);
    }

    @Bean
    org.enrollcheck.core.store.InMemorySignInAttemptStore signInAttemptStore() {
      return new org.enrollcheck.core.store.InMemorySignInAttemptStore();
    }

    @Bean
    org.enrollcheck.core.approval.InMemoryApprovalStore approvalStore(org.enrollcheck.core.store.InMemoryPacketData data) {
      return new org.enrollcheck.core.approval.InMemoryApprovalStore(data);
    }

    @Bean
    org.enrollcheck.core.store.InMemoryModelConnectionStore modelConnectionStore() {
      return new org.enrollcheck.core.store.InMemoryModelConnectionStore();
    }

    /** DR-16: deleting an organization from every in-memory store (parity with PostgreSQL). */
    @Bean
    org.enrollcheck.core.offboarding.OffboardingStore offboardingStore(InMemoryOrganizationStore orgs,
        InMemoryUserStore users, org.enrollcheck.core.store.InMemoryPacketData packets,
        org.enrollcheck.core.store.InMemoryPolicyData policies,
        org.enrollcheck.core.store.InMemoryRequirementData requirements,
        org.enrollcheck.core.approval.InMemoryApprovalStore approvals,
        org.enrollcheck.core.store.InMemoryModelConnectionStore models,
        org.enrollcheck.core.store.InMemorySignInAttemptStore attempts) {
      return new org.enrollcheck.core.offboarding.InMemoryOffboardingStore(orgs, users, packets, policies,
          requirements, approvals, models, attempts);
    }
  }

  /** Spring's environment (system environment, then properties) as the map PgDatabase reads. */
  static final class EnvironmentMap extends java.util.AbstractMap<String, String> {
    private final Environment env;

    EnvironmentMap(Environment env) {
      this.env = env;
    }

    @Override
    public String get(Object key) {
      return env.getProperty(String.valueOf(key));
    }

    @Override
    public String getOrDefault(Object key, String fallback) {
      String v = get(key);
      return v == null ? fallback : v;
    }

    @Override
    public java.util.Set<Entry<String, String>> entrySet() {
      throw new UnsupportedOperationException("look up single keys only");
    }
  }
}
