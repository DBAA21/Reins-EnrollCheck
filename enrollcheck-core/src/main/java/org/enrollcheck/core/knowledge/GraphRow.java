package org.enrollcheck.core.knowledge;

import java.util.LinkedHashMap;
import java.util.Map;

/** One row a read query returned, as plain values (strings, numbers, lists). */
public record GraphRow(Map<String, Object> values) {
  public GraphRow {
    values = java.util.Collections.unmodifiableMap(new LinkedHashMap<>(values));
  }
}
