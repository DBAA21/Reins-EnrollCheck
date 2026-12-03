package org.enrollcheck.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** A plugin's regulation passages, each with a section label. */
public record Corpus(List<Passage> passages) {

  public Corpus {
    passages = List.copyOf(passages);
    Map<String, Passage> seen = new LinkedHashMap<>();
    for (Passage p : passages) {
      if (seen.putIfAbsent(p.chunkId(), p) != null) {
        throw new IllegalArgumentException("duplicate chunkId in corpus: " + p.chunkId());
      }
    }
  }

  /**
   * One corpus from several sources, such as one regulation per file. Passages keep their order;
   * a chunkId that appears in two sources is rejected.
   */
  public static Corpus merge(List<Corpus> sources) {
    List<Passage> all = new ArrayList<>();
    sources.forEach(c -> all.addAll(c.passages()));
    return new Corpus(all);
  }

  public Optional<Passage> passage(String chunkId) {
    return passages.stream().filter(p -> p.chunkId().equals(chunkId)).findFirst();
  }

  /**
   * Builds passages from Markdown, one per {@code ## <section label>} heading. The chunkId is
   * {@code <sourceId>#<slug of the section label>}. A {@code # <title>} line before the first section names the
   * source of every passage (api 1.4); other text before the first heading is ignored.
   * (Sentence-window and size-based chunking come with the knowledge layer in M2.)
   */
  public static Corpus fromMarkdown(String sourceId, String markdown) {
    Objects.requireNonNull(sourceId, "sourceId");
    List<Passage> out = new ArrayList<>();
    String section = null;
    String title = null;
    StringBuilder body = new StringBuilder();
    for (String line : markdown.split("\\R", -1)) {
      if (section == null && title == null && line.startsWith("# ")) {
        title = line.substring(2).trim();
      } else if (line.startsWith("## ")) {
        if (section != null) {
          out.add(passage(sourceId, section, body, title));
        }
        section = line.substring(3).trim();
        body.setLength(0);
      } else if (section != null) {
        body.append(line).append('\n');
      }
    }
    if (section != null) {
      out.add(passage(sourceId, section, body, title));
    }
    return new Corpus(out);
  }

  private static Passage passage(String sourceId, String section, StringBuilder body, String title) {
    return new Passage(sourceId + "#" + slug(section), section, body.toString().strip(), title);
  }

  static String slug(String label) {
    return label.toLowerCase(java.util.Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("(^-|-$)", "");
  }
}
