package org.enrollcheck.core.spi;

import java.util.Map;
import java.util.Objects;

/** One standard check on a requirement, such as {@code presence} or {@code signature: {field: x}}. */
public record CheckSpec(String kind, Map<String, Object> params) {
  public CheckSpec {
    Objects.requireNonNull(kind, "kind");
    params = Map.copyOf(params);
  }
}
