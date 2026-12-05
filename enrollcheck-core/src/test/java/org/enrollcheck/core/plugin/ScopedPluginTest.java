package org.enrollcheck.core.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.enrollcheck.api.BusinessCalendar;
import org.enrollcheck.api.EnrollCheckPlugin;
import org.enrollcheck.api.Passage;
import org.enrollcheck.core.knowledge.KnowledgeScope;
import org.enrollcheck.core.knowledge.OrgKnowledge;
import org.enrollcheck.core.store.OrgId;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.Test;

/** KL-03, review finding 7: a session's scoped plugin adds its organization's policies and delegates everything else. */
class ScopedPluginTest {

  static final OrgId ORG = OrgId.random();
  static final Passage POLICY = new Passage("policy:doc-1#1", "Badges", "Holders wear their badge.", "Site rules");

  static OrgKnowledge knowledge() {
    return OrgKnowledge.of(ORG, FakePlugin.ID, List.of(POLICY));
  }

  /** A plugin that overrides the default calendar(): the scoped plugin must keep it, not fall back to usFederal. */
  static final class OwnCalendarPlugin extends FakePlugin {
    static final BusinessCalendar CALENDAR = date -> !date.equals(LocalDate.of(2026, 1, 2));

    @Override
    public BusinessCalendar calendar() {
      return CALENDAR;
    }
  }

  @Test
  void theCorpusIsThePluginsPassagesThenTheSnapshot() {
    var base = new FakePlugin();
    var scoped = ScopedPlugin.of(base, ORG, knowledge());
    assertThat(scoped).isInstanceOf(ScopedPlugin.class);
    assertThat(scoped.corpus().passages()).containsExactlyElementsOf(
        java.util.stream.Stream.concat(base.corpus().passages().stream(), java.util.stream.Stream.of(POLICY)).toList());
    assertThat(scoped.corpus().passage("policy:doc-1#1")).contains(POLICY);
    assertThat(scoped.corpus()).as("computed once").isSameAs(scoped.corpus());
  }

  @Test
  void everyPluginMethodIsDelegatedIncludingDefaults() throws Exception {
    var base = new OwnCalendarPlugin();
    var scoped = ScopedPlugin.of(base, ORG, knowledge());
    for (Method m : EnrollCheckPlugin.class.getMethods()) {
      if (Modifier.isStatic(m.getModifiers())) {
        continue;
      }
      assertThat(m.getParameterCount()).as(m.getName() + " takes no arguments; extend this test").isZero();
      // Declared on ScopedPlugin itself: an inherited default would silently skip the plugin's override.
      Method own = ScopedPlugin.class.getMethod(m.getName());
      assertThat(own.getDeclaringClass()).as(m.getName()).isEqualTo(ScopedPlugin.class);
      if (m.getName().equals("corpus")) {
        continue;
      }
      assertThat(m.invoke(scoped)).as(m.getName()).isSameAs(m.invoke(base));
    }
    assertThat(scoped.calendar()).isSameAs(OwnCalendarPlugin.CALENDAR);
    assertThat(Arrays.stream(EnrollCheckPlugin.class.getMethods()).map(Method::getName))
        .contains("calendar", "id", "requirements", "rules", "corpus", "actionsRequiringApproval");
  }

  @Test
  void noKnowledgeGivesThePluginItself() {
    var base = new FakePlugin();
    assertThat(ScopedPlugin.of(base, ORG, OrgKnowledge.NONE)).isSameAs(base);
    assertThat(ScopedPlugin.knowledgeOf(base)).isEqualTo(OrgKnowledge.NONE);
    assertThat(ScopedPlugin.scopeOf(ORG, base)).isEqualTo(KnowledgeScope.none(ORG));
  }

  @Test
  void anotherOrganizationsOrPluginsSnapshotIsRefused() {
    assertThatThrownBy(() -> ScopedPlugin.of(new FakePlugin(), OrgId.random(), knowledge()))
        .isInstanceOf(IllegalArgumentException.class);
    var otherPlugin = OrgKnowledge.of(ORG, "another-plugin", List.of(POLICY));
    assertThatThrownBy(() -> ScopedPlugin.of(new FakePlugin(), ORG, otherPlugin))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> KnowledgeScope.of(OrgId.random(), knowledge()))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void theScopeCarriesTheSnapshotIds() {
    var scoped = ScopedPlugin.of(new FakePlugin(), ORG, knowledge());
    var scope = ScopedPlugin.scopeOf(ORG, scoped);
    assertThat(scope.allowedPolicyIds()).containsExactly("policy:doc-1#1");
    assertThat(scope.allows("policy:doc-1#1")).isTrue();
    assertThat(scope.allows("policy:doc-2#1")).isFalse();
    assertThat(scope.allows("permit-rules#section-1-identity")).isTrue();
  }

  @Test
  void aScopedPluginIsNotScopedTwice() {
    var scoped = ScopedPlugin.of(new FakePlugin(), ORG, knowledge());
    assertThatThrownBy(() -> ScopedPlugin.of(scoped, ORG, knowledge())).isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void snapshotPassagesMustUseThePolicyPrefix() {
    assertThatThrownBy(() -> OrgKnowledge.of(ORG, FakePlugin.ID,
        List.of(new Passage("permit-rules#section-1-identity", "x", "y"))))
        .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("policy:");
  }
}
