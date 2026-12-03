package org.enrollcheck.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** PX-04: the plugin API's version is set in its pom and in enrollcheck-bom; the two must agree. */
class ApiVersionTest {

  @Test
  void theBomNamesThisModulesVersion() throws Exception {
    String pom = Files.readString(Path.of("pom.xml"));
    String bom = Files.readString(Path.of("..", "enrollcheck-bom", "pom.xml"));
    var own = Pattern.compile("<artifactId>enrollcheck-plugin-api</artifactId>\\s*(?:<!--.*?-->\\s*)?<version>([^<]+)</version>",
        Pattern.DOTALL).matcher(pom);
    var inBom = Pattern.compile("<enrollcheck\\.plugin-api\\.version>([^<]+)</enrollcheck\\.plugin-api\\.version>").matcher(bom);
    assertThat(own.find()).as("version in enrollcheck-plugin-api/pom.xml").isTrue();
    assertThat(inBom.find()).as("enrollcheck.plugin-api.version in enrollcheck-bom/pom.xml").isTrue();
    assertThat(inBom.group(1)).isEqualTo(own.group(1));
  }
}
