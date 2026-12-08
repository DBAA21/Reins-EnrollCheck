package org.enrollcheck.core.requirements;

import java.util.List;
import java.util.Optional;
import org.enrollcheck.api.CheckSpec;
import org.enrollcheck.api.Requirement;
import org.enrollcheck.api.RequirementSet;

/**
 * Which checks an organization can make stricter, and by how much (KL-05). Only a limit can be tightened: an expiry
 * check's validity window ({@code validFor}) and a deadline check's {@code within}. A stricter value is a whole number
 * from {@link #MINIMUM} up to one less than the plugin's value, in the same unit; a validity in years is counted in
 * months, so it can be shortened by months. A check offers no limit when nothing stricter exists (a plugin value of 1)
 * or when another check of its requirement has the same kind and field (a tightened value couldn't be matched to one
 * of them).
 */
public final class Tightening {

  /** The lowest value a limit can be tightened to (owner decision 12: a deadline of 0 is not offered). */
  public static final long MINIMUM = 1;

  private Tightening() {}

  /**
   * One check's limit. {@code pluginUnit} is the unit the plugin declares; {@code unit} and {@code pluginValue} are in
   * the unit an organization works in (years as months).
   */
  public record Limit(int checkIndex, String kind, String field, String pluginUnit, String unit, long pluginValue) {

    /** The highest value an organization may set. */
    public long maximum() {
      return pluginValue - 1;
    }
  }

  /** The limit of the {@code checkIndex}-th check (from 0) of {@code r}, if it has one an organization can tighten. */
  public static Optional<Limit> limitOf(Requirement r, int checkIndex) {
    if (checkIndex < 0 || checkIndex >= r.checks().size()) {
      return Optional.empty();
    }
    CheckSpec c = r.checks().get(checkIndex);
    Optional<Limit> raw = raw(c, checkIndex);
    if (raw.isEmpty() || raw.get().pluginValue() <= MINIMUM) {
      return Optional.empty();
    }
    for (int i = 0; i < r.checks().size(); i++) {
      CheckSpec other = r.checks().get(i);
      if (i != checkIndex && other.kind().equals(c.kind()) && raw.get().field().equals(other.params().get("field"))) {
        return Optional.empty();
      }
    }
    return raw;
  }

  private static Optional<Limit> raw(CheckSpec c, int index) {
    String param = switch (c.kind()) {
      case "expiry" -> "validFor";
      case "deadline" -> "within";
      default -> null;
    };
    if (param == null || !(c.params().get("field") instanceof String field)
        || !(c.params().get(param) instanceof Number n) || !(c.params().get("unit") instanceof String unit)) {
      return Optional.empty();
    }
    long value = n.longValue();
    return switch (unit) {
      case "years" -> Optional.of(new Limit(index, c.kind(), field, unit, "months", Math.multiplyExact(value, 12)));
      case "months", "days", "businessDays" -> Optional.of(new Limit(index, c.kind(), field, unit, unit, value));
      default -> Optional.empty();
    };
  }

  /** The check of {@code r} a tightened value matches: its kind, field and plugin unit; empty when it is stale. */
  public static Optional<Limit> match(Requirement r, OrgRequirement.Tightened t) {
    for (int i = 0; i < r.checks().size(); i++) {
      var limit = limitOf(r, i);
      if (limit.isPresent() && limit.get().kind().equals(t.checkKind()) && limit.get().field().equals(t.field())
          && limit.get().pluginUnit().equals(t.pluginUnit()) && limit.get().unit().equals(t.unit())) {
        return limit;
      }
    }
    return Optional.empty();
  }

  /**
   * Whether a tightened value still applies to {@code set}: its check still exists and its value is still stricter
   * than the plugin's (a later plugin release may be stricter itself). One that doesn't apply is superseded.
   */
  public static boolean effective(RequirementSet set, OrgRequirement.Tightened t) {
    return set.requirement(t.requirementId()).flatMap(r -> match(r, t))
        .filter(l -> t.value() >= MINIMUM && t.value() < l.pluginValue()).isPresent();
  }

  /** The outcome of checking a requested stricter value. */
  public sealed interface Outcome {
    /** The value can be saved for this limit. */
    record Stricter(Limit limit) implements Outcome {}

    /** The requirement or check doesn't exist, or the check has no limit an organization can change. */
    record NoLimit() implements Outcome {}

    /** The value isn't usable; {@code message} says why, in staff words. */
    record Refused(String message) implements Outcome {}
  }

  /**
   * KL-05: checks a request to set the {@code checkIndex}-th check of plugin requirement {@code requirementId} to
   * {@code value}. Only a lower whole number from {@link #MINIMUM} is accepted.
   */
  public static Outcome check(RequirementSet set, String requirementId, int checkIndex, long value) {
    if (OrgRequirements.isOrgId(requirementId)) {
      return new Outcome.NoLimit();
    }
    var limit = set.requirement(requirementId).flatMap(r -> limitOf(r, checkIndex));
    if (limit.isEmpty()) {
      return new Outcome.NoLimit();
    }
    long plugin = limit.get().pluginValue();
    if (value >= plugin) {
      return new Outcome.Refused(notLower(plugin));
    }
    if (value < MINIMUM) {
      return new Outcome.Refused(range(limit.get()));
    }
    return new Outcome.Stricter(limit.get());
  }

  /** DESIGN.md, Requirements: the copy for a value that isn't lower than the checklist's. */
  public static String notLower(long pluginValue) {
    return "Enter a number lower than " + pluginValue + ". Organizations can only make requirements stricter.";
  }

  /** The copy for a value that isn't a whole number in range. */
  public static String range(Limit limit) {
    return "Enter a whole number from " + MINIMUM + " to " + limit.maximum() + ".";
  }

  /** "6 months", "1 business day". */
  public static String amount(long value, String unit) {
    String word = switch (unit) {
      case "days" -> "day";
      case "businessDays" -> "business day";
      case "months" -> "month";
      case "years" -> "year";
      default -> unit;
    };
    return value + " " + word + (value == 1 ? "" : "s");
  }

  /** The kinds of checks that can have a limit. */
  public static final List<String> LIMIT_KINDS = List.of("expiry", "deadline");
}
