package org.enrollcheck.core.spi;

import java.util.Map;
import java.util.Objects;

/** When a requirement applies, evaluated against the manifest's applicant attributes (FR-05). */
public sealed interface AppliesWhen {

  boolean test(Map<String, String> attributes);

  /** The requirement always applies. */
  record Always() implements AppliesWhen {
    @Override
    public boolean test(Map<String, String> attributes) {
      return true;
    }
  }

  /** The requirement applies when the attribute equals the value (exact, case-sensitive). */
  record AttributeEquals(String attribute, String value) implements AppliesWhen {
    public AttributeEquals {
      Objects.requireNonNull(attribute, "attribute");
      Objects.requireNonNull(value, "value");
    }

    @Override
    public boolean test(Map<String, String> attributes) {
      return value.equals(attributes.get(attribute));
    }
  }
}
