package org.enrollcheck.core.testkit;

import com.typesafe.config.ConfigFactory;
import java.nio.file.Path;
import org.enrollcheck.core.config.EnrollCheckSettings;

/** Settings for tests: reference.conf defaults plus overrides, with output in a temp dir. */
public final class TestSettings {

  private TestSettings() {}

  /** {@code overrides} is HOCON under {@code enrollcheck}, e.g. {@code "timeouts.reviewer = 300ms"}. */
  public static EnrollCheckSettings create(Path outputDir, String... overrides) {
    StringBuilder sb = new StringBuilder("enrollcheck {\n");
    sb.append("output-dir = \"").append(outputDir.toString().replace("\\", "\\\\")).append("\"\n");
    for (String o : overrides) {
      sb.append(o).append('\n');
    }
    sb.append("}\n");
    return EnrollCheckSettings.from(ConfigFactory.parseString(sb.toString()).withFallback(ConfigFactory.load()));
  }
}
