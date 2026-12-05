package org.enrollcheck.core.actors;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.enrollcheck.core.action.ActionExecutor;
import org.enrollcheck.core.approval.ApprovalListener;
import org.enrollcheck.core.approval.ApprovalMode;
import org.enrollcheck.core.approval.ApprovalStore;
import org.enrollcheck.core.approval.ApprovalTiming;
import org.enrollcheck.core.config.EnrollCheckSettings;
import org.enrollcheck.core.plugin.PluginRegistry;
import org.enrollcheck.core.store.AuditStore;

/**
 * What hand-off mode needs (DR-11), kept apart from {@link SessionDeps}: the approval store, the audit store the
 * ApprovalActor reads and the store's transitions write, the executor, a listener, and the plugins' listed action
 * types by pluginId (checked again before every execution). In {@link ApprovalMode#WAIT} the rest is unused.
 *
 * <p>{@code audit} must be the same audit log the sessions write ({@link SessionDeps#audit()}), and {@code store}'s
 * transitions must append to it.
 */
public record ApprovalDeps(
    ApprovalMode mode,
    ApprovalStore store,
    AuditStore audit,
    ActionExecutor executor,
    ApprovalListener listener,
    Function<String, Set<String>> listedTypes,
    Clock clock,
    ApprovalTiming timing,
    Duration retryDelay,
    Duration executionTimeout,
    int executorMaxAttempts) {

  public ApprovalDeps {
    Objects.requireNonNull(mode, "mode");
    Objects.requireNonNull(store, "store");
    Objects.requireNonNull(audit, "audit");
    Objects.requireNonNull(executor, "executor");
    listener = listener == null ? ApprovalListener.NONE : listener;
    Objects.requireNonNull(listedTypes, "listedTypes");
    Objects.requireNonNull(clock, "clock");
    Objects.requireNonNull(timing, "timing");
    Objects.requireNonNull(retryDelay, "retryDelay");
    Objects.requireNonNull(executionTimeout, "executionTimeout");
    if (executorMaxAttempts < 1) {
      throw new IllegalArgumentException("executorMaxAttempts must be at least 1");
    }
  }

  /** Hand-off with the settings' timing, retry delay, execution timeout and attempts. */
  public static ApprovalDeps handOff(ApprovalStore store, AuditStore audit, ActionExecutor executor,
      ApprovalListener listener, PluginRegistry registry, Clock clock, EnrollCheckSettings settings) {
    return new ApprovalDeps(ApprovalMode.HAND_OFF, store, audit, executor, listener, listedTypes(registry), clock,
        settings.approvalTiming(), settings.approvalRetryDelay(), settings.executionTimeout(),
        settings.executorMaxAttempts());
  }

  /** The action types each installed plugin lists; none for a plugin that is no longer installed. */
  public static Function<String, Set<String>> listedTypes(PluginRegistry registry) {
    return pluginId -> registry.find(pluginId)
        .map(p -> p.actionsRequiringApproval().stream().map(org.enrollcheck.api.ActionType::id)
            .collect(java.util.stream.Collectors.toUnmodifiableSet()))
        .orElse(Set.of());
  }

  public boolean handOff() {
    return mode == ApprovalMode.HAND_OFF;
  }
}
