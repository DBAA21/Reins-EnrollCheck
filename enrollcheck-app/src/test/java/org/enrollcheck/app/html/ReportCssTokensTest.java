package org.enrollcheck.app.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** CLAUDE.md "UI and design": the page uses only DESIGN.md tokens. */
class ReportCssTokensTest {

  private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{3,8}\\b|rgba?\\([^)]*\\)");

  private static String css() throws Exception {
    try (InputStream in = ReportCssTokensTest.class.getClassLoader().getResourceAsStream("report/report.css")) {
      return new String(in.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
    }
  }

  /** The {@code colors:} block of DESIGN.md's front matter: name → value. */
  private static Map<String, String> designColors(String design) {
    String front = design.substring(0, design.indexOf("\n---", 4));
    String block = front.substring(front.indexOf("\ncolors:"), front.indexOf("\ntypography:"));
    Map<String, String> colors = new LinkedHashMap<>();
    Matcher m = Pattern.compile("\\n\\s+([a-z0-9-]+):\\s*\"([^\"]+)\"").matcher(block);
    while (m.find()) {
      colors.put(m.group(1), m.group(2).toLowerCase());
    }
    return colors;
  }

  @Test
  void everyColorComesFromDesignMd() throws Exception {
    String design = Files.readString(Path.of("..", "DESIGN.md"));
    Map<String, String> tokens = designColors(design);
    assertThat(tokens).containsKeys("primary", "ink", "danger-fg", "overlay-scrim");

    String css = css();
    int rootStart = css.indexOf(":root {");
    String root = css.substring(rootStart, css.indexOf('}', rootStart));
    String outside = css.substring(0, rootStart) + css.substring(css.indexOf('}', rootStart));

    // Outside :root, no literal colors: everything goes through a var().
    Matcher literal = COLOR.matcher(outside);
    String found = literal.find() ? literal.group() : null;
    assertThat(found).as("color literal outside :root").isNull();

    Matcher decl = Pattern.compile("--([a-z0-9-]+):\\s*([^;]+);").matcher(root);
    int colorVars = 0;
    while (decl.find()) {
      String name = decl.group(1);
      String value = decl.group(2).strip().toLowerCase();
      if (name.startsWith("color-")) {
        String token = name.substring("color-".length());
        assertThat(tokens).as("--" + name + " is not a DESIGN.md color").containsKey(token);
        assertThat(value).as("--" + name).isEqualTo(tokens.get(token));
        colorVars++;
      } else if (COLOR.matcher(value).find()) {
        // Other values with a color (the floating shadow) must appear verbatim in DESIGN.md.
        assertThat(design).as("--" + name).contains(decl.group(2).strip());
      }
    }
    assertThat(colorVars).isGreaterThan(20);

    // Every var(--color-x) used is declared.
    Matcher use = Pattern.compile("var\\(--(color-[a-z0-9-]+)\\)").matcher(outside);
    while (use.find()) {
      assertThat(root).as(use.group(1)).contains("--" + use.group(1) + ":");
    }
  }

  @Test
  void fontsAndIconsAreBundledNotFetched() throws Exception {
    String html = ReportHtml.render(ReportFixtures.fullReport(),
        new ReportHtml.TrajectoryInput(ReportFixtures.fullTrajectory(), null), java.util.Optional.empty(),
        java.time.ZoneId.of("UTC"));
    assertThat(html).contains("font-family:\"Inter\";font-style:normal;font-weight:400")
        .contains("font-family:\"Inter\";font-style:normal;font-weight:500")
        .contains("font-family:\"Inter\";font-style:normal;font-weight:600")
        .contains("font-family:\"JetBrains Mono\"").contains("font-display:swap")
        .contains("src:url(data:font/woff2;base64,");
    // Nothing loads from the network: no http(s) URLs in src/href attributes or CSS url().
    assertThat(html).doesNotContainPattern("(src|href)=\"https?:").doesNotContainPattern("url\\(\"?https?:");
  }
}
