package org.enrollcheck.core.actors;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;

/**
 * NFR-07: a stable hash of the versioned prompt templates the Reviewer and the Judge send, recorded per evaluation
 * run. The templates are the fixed texts in {@link ReviewerPrompts} and {@link JudgePrompts}; domain content comes
 * from the plugin and the packet and is not part of the hash. Prompts with organization policies or added
 * requirements (KL-03, KL-04) have their own version, {@link #withOrganizationKnowledge()}.
 *
 * <p>Not covered: the framing text the user-message builders write and the tool definitions. Those are pinned
 * byte for byte by {@code PromptByteIdentityTest}; {@code PromptHashTest} pins this hash, so changing a template
 * means updating the pinned value, which moves the hash in eval output.
 */
public final class PromptHash {

  private PromptHash() {}

  /** The templates every review may send, by name. */
  static SortedMap<String, String> baseTemplates() {
    SortedMap<String, String> t = new TreeMap<>();
    t.put("reviewer.extract-system", ReviewerPrompts.EXTRACT_SYSTEM);
    t.put("reviewer.propose-system", ReviewerPrompts.PROPOSE_SYSTEM);
    t.put("reviewer.graph-tools-note", ReviewerPrompts.GRAPH_TOOLS_NOTE);
    t.put("reviewer.baseline-system", ReviewerPrompts.BASELINE_SYSTEM);
    t.put("reviewer.revise-system", ReviewerPrompts.REVISE_SYSTEM);
    t.put("reviewer.correction", ReviewerPrompts.CORRECTION);
    t.put("judge.system", JudgePrompts.SYSTEM);
    t.put("judge.correction", JudgePrompts.CORRECTION);
    t.put("judge.no-call", JudgePrompts.NO_CALL);
    return t;
  }

  /** The base templates plus those added only when the organization has policies or added requirements. */
  static SortedMap<String, String> organizationTemplates() {
    SortedMap<String, String> t = baseTemplates();
    t.put("reviewer.policy-note", ReviewerPrompts.POLICY_NOTE);
    t.put("reviewer.policy-header", ReviewerPrompts.POLICY_HEADER);
    t.put("reviewer.org-marker", ReviewerPrompts.ORG_MARKER);
    t.put("reviewer.max-policy-chars", String.valueOf(ReviewerPrompts.MAX_POLICY_CHARS));
    t.put("judge.policy-note", JudgePrompts.POLICY_NOTE);
    return t;
  }

  /** The prompt hash of a review without organization knowledge, such as an evaluation run (12 hex characters). */
  public static String current() {
    return of(baseTemplates());
  }

  /** The prompt hash of a review with organization policies or added requirements. */
  public static String withOrganizationKnowledge() {
    return of(organizationTemplates());
  }

  /** SHA-256 over the templates in name order; each name and text is length-prefixed so no two sets collide. */
  static String of(Map<String, String> templates) {
    StringBuilder sb = new StringBuilder();
    new TreeMap<>(templates).forEach((name, text) -> sb.append(name.length()).append(':').append(name)
        .append(text.length()).append(':').append(text));
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(sb.toString().getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest).substring(0, 12);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 is not available", e);
    }
  }
}
