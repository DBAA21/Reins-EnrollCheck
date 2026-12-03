package org.enrollcheck.app.html;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.app.html.StatusMapping.Tag;
import org.enrollcheck.core.model.ActionStatus;
import org.enrollcheck.core.model.Evidence;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingStatus;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Origin;
import org.junit.jupiter.api.Test;

/** The page's statuses are exactly DESIGN.md "i. SPEC enum mapping", read from the file itself. */
class StatusMappingTest {

  private static final Path DESIGN = Path.of("..", "DESIGN.md");

  /** Rows of the markdown table under {@code heading} in section i: first cell → the other cells. */
  private static Map<String, List<String>> table(String heading) throws Exception {
    String text = Files.readString(DESIGN);
    int section = text.indexOf("### i. SPEC enum mapping");
    int start = text.indexOf(heading, section);
    assertThat(start).as(heading).isGreaterThan(section);
    Map<String, List<String>> rows = new LinkedHashMap<>();
    for (String line : text.substring(start).split("\\R")) {
      if (line.startsWith("| ") && !line.startsWith("| SPEC enum")) {
        List<String> cells = new ArrayList<>();
        for (String c : line.split("\\|")) {
          if (!c.isBlank()) {
            cells.add(c.strip().replace("`", ""));
          }
        }
        for (String key : cells.get(0).split(",\\s*")) {
          rows.put(key.strip(), cells.subList(1, cells.size()));
        }
      } else if (!rows.isEmpty() && !line.startsWith("|")) {
        break;
      }
    }
    return rows;
  }

  private static void assertTagMatches(Tag t, List<String> row, String what) {
    // row: label, tone (a DESIGN.md x-fg / x-bg pair), icon
    assertThat(t.label()).as(what).isEqualTo(row.get(0));
    assertThat(row.get(1)).as(what).isEqualTo(t.role());
    assertThat(t.icon()).as(what).isEqualTo(row.get(2));
  }

  @Test
  void everyFindingTypeHasTheDesignMdLabel() throws Exception {
    var rows = table("**Finding type → status tag**");
    for (FindingType t : FindingType.values()) {
      assertThat(rows).as(t.name()).containsKey(t.name());
      assertTagMatches(StatusMapping.type(t), rows.get(t.name()), t.name());
    }
  }

  @Test
  void everyActionStatusHasTheDesignMdLabel() throws Exception {
    var rows = table("**Action status → approval state**");
    for (ActionStatus s : ActionStatus.values()) {
      assertThat(rows).as(s.name()).containsKey(s.name());
      assertTagMatches(StatusMapping.action(s), rows.get(s.name()), s.name());
    }
  }

  @Test
  void everyFindingStatusHasTheDesignMdSecondCheck() throws Exception {
    var rows = table("**Finding status → second check**");
    for (FindingStatus s : FindingStatus.values()) {
      String key = rows.keySet().stream().filter(k -> k.startsWith(s.name())).findFirst().orElse(null);
      assertThat(key).as(s.name()).isNotNull();
      String shownAs = rows.get(key).get(0);
      var sc = StatusMapping.secondCheck(s);
      if (sc == null) {
        assertThat(s).isEqualTo(FindingStatus.REJECTED);
        assertThat(shownAs).contains("Not shown to staff");
      } else {
        assertThat(shownAs).as(s.name()).contains("\"" + sc.label() + "\" (" + sc.icon() + ", " + sc.role() + ")");
      }
    }
    assertThat(rows.get("UNVERIFIED").get(0)).contains("\"" + StatusMapping.NEEDS_REVIEW.label() + "\"")
        .contains("(" + StatusMapping.NEEDS_REVIEW.role() + ", " + StatusMapping.NEEDS_REVIEW.icon() + ")")
        .contains(StatusMapping.NEEDS_REVIEW.icon());
  }

  private static Finding f(FindingType type, FindingStatus status) {
    return new Finding("x", "R-1", null, type, Origin.RULE, "d", List.of(Evidence.absence(List.of())), List.of(),
        status, null);
  }

  @Test
  void overallStatusIsTheMostSevere() throws Exception {
    // DESIGN.md pattern a: Missing > Expired > Needs signature > Doesn't match > Late > Needs review > Complete.
    String order = Files.readString(DESIGN).lines().filter(l -> l.contains("**Overall packet order**"))
        .findFirst().orElseThrow();
    List<Tag> expected = List.of(StatusMapping.MISSING, StatusMapping.EXPIRED, StatusMapping.UNSIGNED,
        StatusMapping.INCONSISTENT, StatusMapping.LATE, StatusMapping.NEEDS_REVIEW, StatusMapping.COMPLETE);
    int last = -1;
    for (int i = 0; i < expected.size(); i++) {
      int at = order.indexOf(expected.get(i).label());
      assertThat(at).as(expected.get(i).label()).isGreaterThan(last);
      last = at;
      if (i > 0) {
        assertThat(expected.get(i - 1).severity()).isGreaterThan(expected.get(i).severity());
      }
    }

    assertThat(StatusMapping.overall(List.of())).isEqualTo(StatusMapping.COMPLETE);
    assertThat(StatusMapping.overall(List.of(f(FindingType.INCONSISTENT, FindingStatus.VERIFIED),
        f(FindingType.LATE, FindingStatus.VERIFIED)))).isEqualTo(StatusMapping.INCONSISTENT);
    // An UNVERIFIED MISSING shows as Needs review, so it doesn't make the packet "Missing".
    assertThat(StatusMapping.overall(List.of(f(FindingType.MISSING, FindingStatus.UNVERIFIED),
        f(FindingType.UNSIGNED, FindingStatus.PROPOSED)))).isEqualTo(StatusMapping.UNSIGNED);
    // A withdrawn (REJECTED) finding doesn't count.
    assertThat(StatusMapping.overall(List.of(f(FindingType.MISSING, FindingStatus.REJECTED))))
        .isEqualTo(StatusMapping.COMPLETE);
    // A session that stopped is never Complete.
    for (var st : org.enrollcheck.core.model.SessionStatus.values()) {
      var whenEmpty = st == org.enrollcheck.core.model.SessionStatus.COMPLETED ? StatusMapping.COMPLETE
          : StatusMapping.NOT_CHECKED;
      assertThat(StatusMapping.overall(List.of(), st)).as(st.name()).isEqualTo(whenEmpty);
    }
    assertThat(StatusMapping.overall(List.of(f(FindingType.LATE, FindingStatus.VERIFIED)),
        org.enrollcheck.core.model.SessionStatus.FAILED)).isEqualTo(StatusMapping.LATE);
  }
}
