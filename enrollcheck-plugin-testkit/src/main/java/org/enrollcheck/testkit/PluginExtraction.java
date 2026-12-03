package org.enrollcheck.testkit;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.MalformedInputException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * PX-02 and PX-03: a plugin module can be copied out of this repository as it is. Its pom has no parent,
 * and no source, resource or test-set file points outside the module: no path starting with {@code ..},
 * and no repo-root path into a module folder such as {@code enrollcheck-cli/target/enrollcheck.jar}.
 */
public final class PluginExtraction {

  private static final Pattern PARENT = Pattern.compile("<parent>|<relativePath>");
  /** "../x", "..\\x" or Path.of("..", ...). */
  private static final Pattern LEAVES_MODULE = Pattern.compile("\"\\.\\.[/\\\\\"]|'\\.\\./|(^|[\\s(=:])\\.\\./");
  /** A path from the repo root into a module, e.g. "enrollcheck-cli/target/..." or "plugin-x/samples". */
  private static final Pattern MODULE_PATH = Pattern.compile("(^|[^\\w./-])(enrollcheck-[a-z-]+|plugin-[a-z0-9-]+)/");
  private static final Set<String> SKIPPED_DIRS = Set.of("target", "node_modules", ".git");

  private PluginExtraction() {}

  /** Problems found in the plugin module at {@code moduleDir} (for a plugin's own test: {@code Path.of("")}). */
  public static List<String> problems(Path moduleDir) {
    Path dir = moduleDir.toAbsolutePath().normalize();
    List<String> problems = new ArrayList<>();
    String pom = read(dir.resolve("pom.xml"));
    if (pom == null) {
      problems.add("no pom.xml in " + dir);
    } else if (PARENT.matcher(pom).find()) {
      problems.add("pom.xml has a parent; take versions from enrollcheck-bom instead (PX-03)");
    }
    try (Stream<Path> files = Files.walk(dir)) {
      files.filter(Files::isRegularFile)
          .filter(f -> dir.relativize(f).getNameCount() > 1 || !f.getFileName().toString().equals("pom.xml"))
          .filter(f -> !skipped(dir.relativize(f)))
          .forEach(f -> {
            String text = read(f);
            if (text == null) {
              return;
            }
            String[] lines = text.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
              if (LEAVES_MODULE.matcher(lines[i]).find() || MODULE_PATH.matcher(lines[i]).find()) {
                problems.add(dir.relativize(f) + ":" + (i + 1) + " points outside the module (PX-02): " + lines[i].strip());
              }
            }
          });
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return problems;
  }

  /** Throws an AssertionError that lists every problem. */
  public static void assertSelfContained(Path moduleDir) {
    List<String> problems = problems(moduleDir);
    if (!problems.isEmpty()) {
      throw new AssertionError("The plugin module is not self-contained:\n  " + String.join("\n  ", problems));
    }
  }

  private static boolean skipped(Path relative) {
    for (Path part : relative) {
      if (SKIPPED_DIRS.contains(part.toString())) {
        return true;
      }
    }
    return false;
  }

  /** The file as UTF-8 text, or null if it is binary (PDFs, fonts). */
  private static String read(Path file) {
    if (!Files.exists(file)) {
      return null;
    }
    try {
      return Files.readString(file, StandardCharsets.UTF_8);
    } catch (MalformedInputException e) {
      return null;
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }
}
