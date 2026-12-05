package org.enrollcheck.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.enrollcheck.api.Corpus;
import org.enrollcheck.api.Passage;

/**
 * Splits one organization policy document's text into citable passages and embedding chunks (KL-01, KR-01).
 *
 * <p>Passages: a Markdown heading line ({@code #} to {@code ######}) starts a new passage and names its section;
 * otherwise paragraphs (separated by blank lines) are gathered into passages of up to {@code maxWords} words. A single
 * paragraph longer than that stays one passage. Passage ids are {@code policy:<documentId>#<n>} (n from 1), a pure
 * function of the text, so re-indexing the same text gives the same ids. The section label is the heading, or the
 * document title with the passage number.
 *
 * <p>Chunks: the passages go through the same {@link Chunker} windows as the shared regulations, so a long passage
 * becomes {@code <passageId>~<n>} windows that all keep their {@code passageId}; search collapses them back into the
 * passage, which is what citations use.
 *
 * <p>A document with more than {@code maxPassages} passages is refused as a whole ({@link TooManyPassages}); nothing
 * of it is indexed.
 */
public final class PolicyChunker {

  public static final int DEFAULT_MAX_PASSAGES = 500;

  private final Chunker chunker;
  private final int maxWords;
  private final int maxPassages;

  public PolicyChunker() {
    this(new Chunker(), Chunker.DEFAULT_MAX_WORDS, DEFAULT_MAX_PASSAGES);
  }

  public PolicyChunker(Chunker chunker, int maxWords, int maxPassages) {
    if (maxWords < 1 || maxPassages < 1) {
      throw new IllegalArgumentException("need maxWords >= 1 and maxPassages >= 1");
    }
    this.chunker = Objects.requireNonNull(chunker, "chunker");
    this.maxWords = maxWords;
    this.maxPassages = maxPassages;
  }

  /** The passages and their chunks. Both are empty for a document without text. */
  public record Result(List<Passage> passages, List<Chunk> chunks) {
    public Result {
      passages = List.copyOf(passages);
      chunks = List.copyOf(chunks);
    }
  }

  /** A document with more passages than the limit; the message is a plain sentence without document text. */
  public static final class TooManyPassages extends IllegalArgumentException {
    public TooManyPassages(int limit) {
      super("The document has more than " + limit + " passages.");
    }
  }

  public Result chunk(String documentId, String title, String text) {
    PassageScope.checkDocumentId(documentId);
    String name = title == null || title.isBlank() ? documentId : title.strip();
    List<Passage> passages = new ArrayList<>();
    String heading = null;
    StringBuilder body = new StringBuilder();
    int words = 0;
    for (String para : paragraphs(text == null ? "" : text)) {
      if (HEADING.matcher(para).matches()) {
        add(passages, documentId, name, heading, body);
        body.setLength(0);
        words = 0;
        heading = para.replaceFirst("#{1,6}\\s+", "").strip();
        continue;
      }
      int n = para.split("\\s+").length;
      if (words > 0 && words + n > maxWords) {
        add(passages, documentId, name, heading, body);
        body.setLength(0);
        words = 0;
      }
      if (body.length() > 0) {
        body.append("\n\n");
      }
      body.append(para);
      words += n;
    }
    add(passages, documentId, name, heading, body);
    return new Result(passages, passages.isEmpty() ? List.of() : chunker.chunk(new Corpus(passages)));
  }

  private void add(List<Passage> out, String documentId, String title, String heading, StringBuilder body) {
    String text = body.toString().strip();
    if (text.isEmpty()) {
      return;
    }
    if (out.size() == maxPassages) {
      throw new TooManyPassages(maxPassages);
    }
    int n = out.size() + 1;
    String section = heading != null ? heading : title + ", part " + n;
    out.add(new Passage(PassageScope.policyPassageId(documentId, n), section, text, title));
  }

  private static final java.util.regex.Pattern HEADING = java.util.regex.Pattern.compile("#{1,6}\\s+\\S.*");

  /** Blank-line separated paragraphs; a heading line is always a paragraph of its own. */
  private static List<String> paragraphs(String text) {
    StringBuilder sb = new StringBuilder();
    for (String line : text.replace("\r\n", "\n").split("\n", -1)) {
      if (HEADING.matcher(line.strip()).matches()) {
        sb.append("\n\n").append(line.strip()).append("\n\n");
      } else {
        sb.append(line).append('\n');
      }
    }
    List<String> out = new ArrayList<>();
    for (String p : sb.toString().split("\\n\\s*\\n")) {
      String s = p.strip();
      if (!s.isEmpty()) {
        out.add(s);
      }
    }
    return out;
  }
}
