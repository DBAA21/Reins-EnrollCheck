package org.enrollcheck.core.action;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import org.enrollcheck.api.ActionType;
import org.enrollcheck.api.model.FindingType;
import org.enrollcheck.core.model.Finding;

/**
 * A document request's draft, built from the plugin's template and the issues it asks about. The review builds the
 * first draft (SessionActor); the web rebuilds it the same way when a person dismisses one of those issues. Pure: no
 * I/O, no state.
 */
public final class ActionDrafts {

  private ActionDrafts() {}

  /**
   * {@code t}'s template with {@code {{packetId}}} and {@code {{findings}}} filled in. {@code documentTypeOf}: a
   * requirement id's document type, or null.
   */
  public static String draft(ActionType t, String packetId, List<Finding> verified,
      Function<String, String> documentTypeOf) {
    return t.draftTemplate().replace("{{packetId}}", packetId).replace("{{findings}}", list(verified, documentTypeOf));
  }

  /**
   * The draft's list of issues, one line per issue, as the recipient reads it: no internal ids. A document reported
   * missing by more than one requirement (say a checklist requirement and an organization's added one for the same
   * document type) is listed once, as is any line that repeats word for word. {@code documentTypeOf}: a requirement
   * id's document type, or null.
   */
  public static String list(List<Finding> verified, Function<String, String> documentTypeOf) {
    Set<String> seen = new HashSet<>();
    List<String> lines = new ArrayList<>();
    for (Finding f : verified) {
      String line = "- " + f.description();
      String type = f.type() == FindingType.MISSING ? documentTypeOf.apply(f.requirementId()) : null;
      boolean fresh = seen.add("line:" + line);
      if (type != null) {
        fresh = seen.add("missing:" + type) && fresh;
      }
      if (fresh) {
        lines.add(line);
      }
    }
    return String.join("\n", lines);
  }
}
