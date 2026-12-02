package org.enrollcheck.plugin.daycare;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.enrollcheck.core.model.Finding;
import org.enrollcheck.core.model.FindingType;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.packet.ManifestLoader;
import org.enrollcheck.core.requirements.RuleEngine;
import org.enrollcheck.core.spi.ExtractedDocument;
import org.enrollcheck.core.spi.ExtractedField;
import org.enrollcheck.core.spi.PacketFacts;
import org.junit.jupiter.api.Test;

/** The daycare test set (SPEC section 9, D2): well-formed, balanced, and its labels agree with the rules. */
class TestSetTest {

  static final Path SET = Path.of("testset");
  static final ObjectMapper JSON = new ObjectMapper();
  static final Set<FindingType> DAYCARE_TYPES =
      Set.of(FindingType.MISSING, FindingType.EXPIRED, FindingType.UNSIGNED, FindingType.INCONSISTENT);

  static List<Path> packets() throws Exception {
    try (var dirs = Files.list(SET.resolve("packets"))) {
      return dirs.filter(Files::isDirectory).sorted().toList();
    }
  }

  static JsonNode json(Path p) throws Exception {
    return JSON.readTree(p.toFile());
  }

  /** "DC-02:MISSING" or "DC-02:EXPIRED@d3". */
  static Set<String> labels(JsonNode issues, boolean withDocument) {
    Set<String> out = new HashSet<>();
    issues.forEach(i -> out.add(i.get("requirementId").asText() + ":" + i.get("type").asText()
        + (withDocument && i.has("documentId") ? "@" + i.get("documentId").asText() : "")));
    return out;
  }

  /** The rules' findings when every field is extracted exactly as truth.json says. */
  static List<Finding> ruleFindings(Path dir) throws Exception {
    Packet packet = new ManifestLoader().load(dir);
    Map<String, ExtractedDocument> docs = new LinkedHashMap<>();
    json(dir.resolve("truth.json")).fields().forEachRemaining(e -> {
      Map<String, ExtractedField> fields = new LinkedHashMap<>();
      e.getValue().get("fields").fields().forEachRemaining(f -> fields.put(f.getKey(), f.getValue().isNull()
          ? new ExtractedField(null, null, null) : new ExtractedField(f.getValue().asText(), 1, f.getValue().asText())));
      docs.put(e.getKey(), new ExtractedDocument(e.getKey(), e.getValue().get("documentType").asText(), fields));
    });
    List<Finding> out = new ArrayList<>();
    new RuleEngine(new DaycarePlugin()).run(new PacketFacts(packet, docs)).forEach(r -> out.addAll(r.findings()));
    return out;
  }

  static Set<String> found(List<Finding> findings, boolean withDocument) {
    return findings.stream().map(f -> f.requirementId() + ":" + f.type()
        + (withDocument && f.evidence().get(0).documentId() != null && f.type() != FindingType.INCONSISTENT
            ? "@" + f.evidence().get(0).documentId() : "")).collect(Collectors.toSet());
  }

  @Test
  void hasTwentyGeneratedAndFiveHandWrittenPacketsThatAllLoad() throws Exception {
    var all = packets();
    assertThat(all).hasSize(25);
    assertThat(all.stream().filter(p -> p.getFileName().toString().startsWith("dc-g"))).hasSize(20);
    var known = new DaycarePlugin().requirements().documentTypes().stream().map(t -> t.id()).collect(Collectors.toSet());
    for (Path p : all) {
      Packet packet = new ManifestLoader().load(p);
      assertThat(packet.pluginId()).isEqualTo(DaycarePlugin.ID);
      assertThat(packet.documents()).allSatisfy(d -> assertThat(known).contains(d.declaredType()));
      var expected = json(p.resolve("expected.json"));
      assertThat(expected.get("packetId").asText()).isEqualTo(packet.packetId()).isEqualTo(p.getFileName().toString());
      for (JsonNode i : expected.get("issues")) {
        assertThat(new DaycarePlugin().requirements().requirement(i.get("requirementId").asText())).isPresent();
        assertThat(DAYCARE_TYPES).contains(FindingType.valueOf(i.get("type").asText()));
        if (i.has("documentId")) {
          assertThat(packet.documentIds()).contains(i.get("documentId").asText());
        }
      }
    }
  }

  @Test
  void isBalancedOverallAndInTheTestSplit() throws Exception {
    var split = json(SET.resolve("split.json"));
    List<String> dev = new ArrayList<>();
    List<String> test = new ArrayList<>();
    split.get("dev").forEach(n -> dev.add(n.asText()));
    split.get("test").forEach(n -> test.add(n.asText()));
    assertThat(dev).hasSize(5);
    assertThat(test).hasSize(20).doesNotContainAnyElementsOf(dev);
    var names = packets().stream().map(p -> p.getFileName().toString()).toList();
    assertThat(new HashSet<>(names)).isEqualTo(new HashSet<>(concat(dev, test)));

    for (List<String> group : List.of(names, test)) {
      int clean = 0;
      Map<FindingType, Integer> packetsWith = new LinkedHashMap<>();
      for (String n : group) {
        var issues = json(SET.resolve("packets").resolve(n).resolve("expected.json")).get("issues");
        if (issues.isEmpty()) {
          clean++;
        }
        Set<FindingType> types = new HashSet<>();
        issues.forEach(i -> types.add(FindingType.valueOf(i.get("type").asText())));
        types.forEach(t -> packetsWith.merge(t, 1, Integer::sum));
      }
      assertThat(clean).as("clean packets").isGreaterThanOrEqualTo((int) Math.ceil(group.size() * 0.2));
      for (FindingType t : DAYCARE_TYPES) {
        assertThat(packetsWith.getOrDefault(t, 0)).as("packets with %s", t).isGreaterThanOrEqualTo(3);
      }
    }
  }

  private static List<String> concat(List<String> a, List<String> b) {
    List<String> out = new ArrayList<>(a);
    out.addAll(b);
    return out;
  }

  @Test
  void truthValuesAreVerbatimOnTheirPage() throws Exception {
    for (Path p : packets()) {
      Packet packet = new ManifestLoader().load(p);
      json(p.resolve("truth.json")).fields().forEachRemaining(e -> {
        String text = packet.document(e.getKey()).orElseThrow().pages().get(0).text();
        e.getValue().get("fields").fields().forEachRemaining(f -> {
          if (!f.getValue().isNull()) {
            assertThat(text).as("%s %s.%s", p.getFileName(), e.getKey(), f.getKey()).contains(f.getValue().asText());
          }
        });
      });
    }
  }

  /**
   * The records never contradict themselves by accident: on each immunization record the child is born
   * before every dose, and every dose is before the certification date. (A real review found this once.)
   */
  @Test
  void immunizationDatesAreInOrder() throws Exception {
    var iso = java.util.regex.Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    for (Path p : packets()) {
      JsonNode d2 = json(p.resolve("truth.json")).path("d2").path("fields");
      if (d2.isMissingNode() || d2.path("doseDates").isNull() || d2.path("certificationDate").isNull()) {
        continue;
      }
      var born = org.enrollcheck.core.spi.DateValues.parse(d2.get("childDateOfBirth").asText()).orElseThrow();
      var certified = org.enrollcheck.core.spi.DateValues.parse(d2.get("certificationDate").asText()).orElseThrow();
      var doses = iso.matcher(d2.get("doseDates").asText()).results().map(m -> java.time.LocalDate.parse(m.group())).toList();
      assertThat(doses).as(p.getFileName().toString()).isNotEmpty()
          .allSatisfy(d -> assertThat(d).isAfter(born).isBeforeOrEqualTo(certified));
    }
  }

  /** With perfect extraction, the rules find exactly the labeled issues of every generated packet. */
  @Test
  void rulesOnTruthFieldsMatchEveryGeneratedLabel() throws Exception {
    for (Path p : packets()) {
      if (!p.getFileName().toString().startsWith("dc-g")) {
        continue;
      }
      var expected = labels(json(p.resolve("expected.json")).get("issues"), true);
      assertThat(found(ruleFindings(p), true)).as(p.getFileName().toString()).isEqualTo(expected);
    }
  }

  /** The hard cases are hard on purpose: what perfect extraction plus rules gets right and wrong. */
  @Test
  void hardCasesBehaveAsDocumented() throws Exception {
    Path packets = SET.resolve("packets");
    assertThat(found(ruleFindings(packets.resolve("dc-h01")), false)).as("date formats").isEmpty();
    assertThat(found(ruleFindings(packets.resolve("dc-h02")), false)).as("nickname").containsExactly("DC-05:INCONSISTENT");
    assertThat(found(ruleFindings(packets.resolve("dc-h03")), false)).as("declared type trusted")
        .contains("DC-02:MISSING").doesNotContain("DC-04:MISSING");
    assertThat(found(ruleFindings(packets.resolve("dc-h04")), false)).as("only reading catches it").isEmpty();
    assertThat(found(ruleFindings(packets.resolve("dc-h05")), true)).as("edge of the window")
        .containsExactly("DC-01:EXPIRED@d2");
  }
}
