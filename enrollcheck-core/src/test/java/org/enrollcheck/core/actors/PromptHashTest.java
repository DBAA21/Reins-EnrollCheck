package org.enrollcheck.core.actors;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** NFR-07: the prompt hash recorded per evaluation run. */
class PromptHashTest {

  /**
   * The current versions. Changing a prompt template changes these: update them in the same change, so the new
   * version shows in eval output (run.json and summary.md) under a new hash.
   */
  static final String CURRENT = "b76d74847d40";
  static final String WITH_ORGANIZATION_KNOWLEDGE = "c1e3c3861885";

  @Test
  void theHashesArePinned() {
    assertThat(PromptHash.current()).isEqualTo(CURRENT);
    assertThat(PromptHash.withOrganizationKnowledge()).isEqualTo(WITH_ORGANIZATION_KNOWLEDGE);
  }

  @Test
  void theHashIsStableAndShort() {
    assertThat(PromptHash.current()).isEqualTo(PromptHash.current()).matches("[0-9a-f]{12}");
  }

  @Test
  void promptsWithOrganizationKnowledgeHaveTheirOwnVersion() {
    assertThat(PromptHash.withOrganizationKnowledge()).isNotEqualTo(PromptHash.current());
  }

  @Test
  void anyChangeToATemplateChangesTheHash() {
    var templates = PromptHash.baseTemplates();
    for (String name : templates.keySet()) {
      var changed = new HashMap<>(templates);
      changed.put(name, templates.get(name) + " ");
      assertThat(PromptHash.of(changed)).as(name).isNotEqualTo(PromptHash.current());
    }
    var renamed = new HashMap<>(templates);
    renamed.put("reviewer.extract-system-x", renamed.remove("reviewer.extract-system"));
    assertThat(PromptHash.of(renamed)).isNotEqualTo(PromptHash.current());
  }

  @Test
  void movingTextBetweenNameAndTemplateChangesTheHash() {
    assertThat(PromptHash.of(java.util.Map.of("ab", "c"))).isNotEqualTo(PromptHash.of(java.util.Map.of("a", "bc")));
  }

  /** Every fixed text of ReviewerPrompts and JudgePrompts is in the hash, so a new template can't be left out. */
  @Test
  void everyTemplateConstantIsHashed() throws Exception {
    Set<String> toolNamesOnly = Set.of("SUBMIT_VERDICTS");
    var hashed = PromptHash.organizationTemplates().values();
    List<String> missing = new ArrayList<>();
    for (Class<?> c : List.of(ReviewerPrompts.class, JudgePrompts.class)) {
      for (Field f : c.getDeclaredFields()) {
        int m = f.getModifiers();
        if (!Modifier.isStatic(m) || !Modifier.isFinal(m) || toolNamesOnly.contains(f.getName())) {
          continue;
        }
        if (f.getType() != String.class && f.getType() != int.class) {
          continue;
        }
        f.setAccessible(true);
        String value = String.valueOf(f.get(null));
        if (!hashed.contains(value)) {
          missing.add(c.getSimpleName() + "." + f.getName());
        }
      }
    }
    assertThat(missing).isEmpty();
  }
}
