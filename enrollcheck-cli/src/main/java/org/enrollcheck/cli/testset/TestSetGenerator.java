package org.enrollcheck.cli.testset;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds a labeled synthetic test set from a plugin's {@code generator.yaml} (SPEC section 9): clean
 * packets from templates, plus injected defects whose expected findings are known by construction.
 * Domain-free: every value, template and defect comes from the YAML. Seeded, so the same YAML and
 * seed give byte-identical output.
 *
 * <p>Per packet it writes {@code manifest.json}, the documents, {@code expected.json} (the labels)
 * and {@code truth.json} (the true field values per document, for the offline truth client; it is
 * not in the manifest, so a reviewer never sees it).
 */
public final class TestSetGenerator {

  static final ObjectMapper JSON = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
  private static final ObjectMapper YAML = new ObjectMapper(new YAMLFactory());
  private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{([A-Za-z0-9_]+)(?:\\|([a-z]+))?}}");

  private final Path specDir;
  private final JsonNode spec;

  public TestSetGenerator(Path generatorYaml) throws IOException {
    this.specDir = generatorYaml.toAbsolutePath().getParent();
    this.spec = YAML.readTree(generatorYaml.toFile());
  }

  public long seed() {
    return spec.path("seed").asLong(1);
  }

  public String packetPrefix() {
    return spec.path("packetPrefix").asText("g");
  }

  /** A defect from the YAML. */
  record Defect(String id, String op, String document, List<String> values, JsonNode params, ArrayNode expect) {}

  /** Generates {@code packets} packets into {@code out}; returns their ids. */
  public List<String> generate(Path out, long seed) throws IOException {
    Random rnd = new Random(seed);
    int count = spec.path("packets").asInt(20);
    int clean = (int) Math.ceil(count * spec.path("cleanShare").asDouble(0.25));
    List<Defect> defects = defects();
    String prefix = packetPrefix();
    List<String> ids = new ArrayList<>();
    int next = 0;
    for (int i = 1; i <= count; i++) {
      String packetId = "%s%02d".formatted(prefix, i);
      List<Defect> chosen = new ArrayList<>();
      // Spread the clean packets out; give the others one defect in turn, sometimes a second.
      boolean isClean = clean > 0 && (i - 1) % Math.max(1, count / clean) == 0 && countClean(ids, out) < clean;
      if (!isClean) {
        chosen.add(defects.get(next++ % defects.size()));
        if (rnd.nextDouble() < spec.path("secondDefectChance").asDouble(0.35)) {
          Defect extra = defects.get(rnd.nextInt(defects.size()));
          if (compatible(chosen, extra)) {
            chosen.add(extra);
          }
        }
      }
      writePacket(out.resolve(packetId), packetId, rnd, chosen);
      ids.add(packetId);
    }
    return ids;
  }

  private static int countClean(List<String> ids, Path out) throws IOException {
    int n = 0;
    for (String id : ids) {
      if (JSON.readTree(out.resolve(id).resolve("expected.json").toFile()).path("issues").isEmpty()) {
        n++;
      }
    }
    return n;
  }

  private List<Defect> defects() {
    List<Defect> out = new ArrayList<>();
    for (JsonNode d : spec.path("defects")) {
      List<String> values = new ArrayList<>();
      if (d.has("value")) {
        values.add(d.get("value").asText());
      }
      d.path("values").forEach(v -> values.add(v.asText()));
      out.add(new Defect(d.get("id").asText(), d.get("op").asText(), d.path("document").asText(null), values, d,
          (ArrayNode) d.path("expect")));
    }
    return out;
  }

  /** Two defects conflict when they touch the same value, or one drops a document the other touches. */
  static boolean compatible(List<Defect> chosen, Defect extra) {
    for (Defect c : chosen) {
      if (c.id().equals(extra.id())) {
        return false;
      }
      boolean sameDoc = c.document() != null && c.document().equals(extra.document());
      if (sameDoc && (c.op().equals("dropDocument") || extra.op().equals("dropDocument"))) {
        return false;
      }
      if (c.values().stream().anyMatch(extra.values()::contains)) {
        return false;
      }
    }
    return true;
  }

  private void writePacket(Path dir, String packetId, Random rnd, List<Defect> defects) throws IOException {
    LocalDate asOf = LocalDate.parse(spec.get("asOfDate").asText());
    Map<String, String> values = values(rnd, asOf);
    Map<String, Map<String, String>> perDoc = new LinkedHashMap<>();   // document -> value overrides
    Set<String> dropped = new HashSet<>();
    for (Defect d : defects) {
      switch (d.op()) {
        case "dropDocument" -> dropped.add(d.document());
        case "blank" -> d.values().forEach(v -> override(perDoc, values, d.document(), v, ""));
        case "setDate" -> {
          String v = d.values().get(0);
          String date = date(d.params().get("date"), rnd, asOf, values).toString();
          override(perDoc, values, d.document(), v, date);
        }
        case "misspell" -> {
          String v = d.values().get(0);
          perDoc.computeIfAbsent(d.document(), k -> new LinkedHashMap<>()).put(v, misspell(values.get(v), rnd));
        }
        default -> throw new IllegalArgumentException("unknown defect op " + d.op());
      }
    }

    Files.createDirectories(dir);
    ObjectNode manifest = JSON.createObjectNode();
    manifest.put("packetId", packetId);
    manifest.put("pluginId", spec.get("plugin").asText());
    manifest.put("asOfDate", asOf.toString());
    // Applicant attributes may use {{value}} templates (e.g. a start date the documents' deadlines count from).
    ObjectNode applicant = manifest.putObject("applicant");
    spec.path("applicant").fields().forEachRemaining(e -> {
      if (e.getValue().isTextual()) {
        applicant.put(e.getKey(), render(e.getValue().asText(), values));
      } else {
        applicant.set(e.getKey(), e.getValue().deepCopy());
      }
    });
    ArrayNode docs = manifest.putArray("documents");
    ObjectNode truth = JSON.createObjectNode();
    for (JsonNode doc : spec.path("documents")) {
      String id = doc.get("documentId").asText();
      if (dropped.contains(id)) {
        continue;
      }
      Map<String, String> v = new LinkedHashMap<>(values);
      v.putAll(perDoc.getOrDefault(id, Map.of()));
      String template = Files.readString(specDir.resolve(doc.get("template").asText()), StandardCharsets.UTF_8);
      Files.writeString(dir.resolve(doc.get("file").asText()), render(template, v), StandardCharsets.UTF_8);
      docs.addObject().put("documentId", id).put("type", doc.get("type").asText()).put("file", doc.get("file").asText());
      ObjectNode fields = truth.putObject(id).put("documentType", doc.get("type").asText()).putObject("fields");
      doc.path("fields").fields().forEachRemaining(f -> {
        String value = render(f.getValue().asText(), v).strip();
        if (value.isEmpty()) {
          fields.putNull(f.getKey());
        } else {
          fields.put(f.getKey(), value);
        }
      });
    }
    ObjectNode expected = JSON.createObjectNode();
    expected.put("packetId", packetId);
    expected.put("source", "generated");
    ArrayNode applied = expected.putArray("defects");
    ArrayNode issues = expected.putArray("issues");
    for (Defect d : defects) {
      applied.add(d.id());
      d.expect().forEach(e -> issues.add(e.deepCopy()));
    }
    write(dir.resolve("manifest.json"), manifest);
    write(dir.resolve("expected.json"), expected);
    write(dir.resolve("truth.json"), truth);
  }

  /** Overrides a value in one document, or, without a document, everywhere. */
  private static void override(Map<String, Map<String, String>> perDoc, Map<String, String> values, String document,
      String name, String value) {
    if (document == null) {
      values.put(name, value);
    } else {
      perDoc.computeIfAbsent(document, k -> new LinkedHashMap<>()).put(name, value);
    }
  }

  /** The packet's values, in YAML order so later ones can refer to earlier ones. */
  private Map<String, String> values(Random rnd, LocalDate asOf) {
    Map<String, String> out = new LinkedHashMap<>();
    spec.path("values").fields().forEachRemaining(e -> {
      JsonNode def = e.getValue();
      String value;
      if (def.has("pick")) {
        value = def.get("pick").get(rnd.nextInt(def.get("pick").size())).asText();
      } else if (def.has("date")) {
        value = date(def.get("date"), rnd, asOf, out).toString();
      } else if (def.has("template")) {
        value = render(def.get("template").asText(), out);
      } else if (def.has("phone")) {
        value = "(555) 01%d-%04d".formatted(rnd.nextInt(10), rnd.nextInt(10_000));
      } else {
        throw new IllegalArgumentException("value " + e.getKey() + " needs pick, date, template or phone");
      }
      out.put(e.getKey(), value);
    });
    return out;
  }

  /** {@code {daysBefore: [min, max]}} the asOfDate, or {@code {after: <value>, days: [min, max]}}. */
  private static LocalDate date(JsonNode def, Random rnd, LocalDate asOf, Map<String, String> values) {
    if (def.has("daysBefore")) {
      return asOf.minusDays(between(rnd, def.get("daysBefore")));
    }
    LocalDate base = LocalDate.parse(values.get(def.get("after").asText()));
    return base.plusDays(between(rnd, def.get("days")));
  }

  private static long between(Random rnd, JsonNode range) {
    long min = range.get(0).asLong();
    long max = range.get(1).asLong();
    return min + (long) (rnd.nextDouble() * (max - min + 1));
  }

  /** {@code {{name}}}, {@code {{name|long}}} (March 4, 2021) or {@code {{name|us}}} (3/4/2021). */
  static String render(String template, Map<String, String> values) {
    Matcher m = PLACEHOLDER.matcher(template);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String v = values.get(m.group(1));
      if (v == null) {
        throw new IllegalArgumentException("unknown placeholder {{" + m.group(1) + "}}");
      }
      if (m.group(2) != null && !v.isEmpty()) {
        LocalDate d = LocalDate.parse(v);
        v = switch (m.group(2)) {
          case "long" -> d.format(DateTimeFormatter.ofPattern("MMMM d, uuuu", Locale.US));
          case "us" -> d.format(DateTimeFormatter.ofPattern("M/d/uuuu", Locale.US));
          default -> throw new IllegalArgumentException("unknown format |" + m.group(2));
        };
      }
      m.appendReplacement(sb, Matcher.quoteReplacement(v));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  /** Swaps two adjacent letters of the last word, e.g. Sample -> Smaple. */
  static String misspell(String name, Random rnd) {
    int start = name.lastIndexOf(' ') + 1;
    String last = name.substring(start);
    if (last.length() < 3) {
      return name + "e";
    }
    int i = 1 + rnd.nextInt(last.length() - 2);
    char[] c = last.toCharArray();
    if (c[i] == c[i + 1]) {
      return name.substring(0, start) + last.substring(0, i) + last.substring(i + 1);
    }
    char t = c[i];
    c[i] = c[i + 1];
    c[i + 1] = t;
    return name.substring(0, start) + new String(c);
  }

  static void write(Path file, JsonNode node) throws IOException {
    Files.writeString(file, JSON.writeValueAsString(node).replace("\r\n", "\n") + "\n", StandardCharsets.UTF_8);
  }
}
