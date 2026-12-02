package org.enrollcheck.core.packet;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.Page;
import org.enrollcheck.core.util.Json;

/**
 * Loads a packet folder: {@code manifest.json} plus document files (FR-01), and extracts text per
 * page (FR-04). Every problem found is reported at once, before any session or LLM call.
 *
 * <pre>{@code
 * { "packetId": "p-1", "pluginId": "x", "asOfDate": "2026-09-01",
 *   "applicant": { "attr": "value" },
 *   "documents": [ { "documentId": "d1", "type": "some_type", "file": "a.txt" } ] }
 * }</pre>
 */
public final class ManifestLoader {

  public static final String MANIFEST = "manifest.json";

  public Packet load(Path packetDir) throws PacketValidationException {
    Path dir = packetDir.toAbsolutePath().normalize();
    Path manifestFile = dir.resolve(MANIFEST);
    if (!Files.isRegularFile(manifestFile)) {
      throw new PacketValidationException(List.of("no " + MANIFEST + " in " + dir));
    }
    JsonNode root;
    try {
      root = Json.mapper().readTree(manifestFile.toFile());
    } catch (IOException e) {
      throw new PacketValidationException(List.of(MANIFEST + " is not valid JSON: " + e.getMessage()));
    }
    if (root == null || !root.isObject()) {
      throw new PacketValidationException(List.of(MANIFEST + " must be a JSON object"));
    }

    List<String> problems = new ArrayList<>();
    String packetId = requiredText(root, "packetId", problems);
    String pluginId = requiredText(root, "pluginId", problems);
    LocalDate asOfDate = null;
    String asOf = requiredText(root, "asOfDate", problems);
    if (asOf != null) {
      try {
        asOfDate = LocalDate.parse(asOf);
      } catch (DateTimeParseException e) {
        problems.add("asOfDate is not an ISO date (YYYY-MM-DD): " + asOf);
      }
    }

    Map<String, String> attributes = new LinkedHashMap<>();
    JsonNode applicant = root.get("applicant");
    if (applicant != null && !applicant.isNull()) {
      if (!applicant.isObject()) {
        problems.add("applicant must be an object");
      } else {
        applicant.fields().forEachRemaining(e -> {
          if (e.getValue().isValueNode() && !e.getValue().isNull()) {
            attributes.put(e.getKey(), e.getValue().asText());
          } else {
            problems.add("applicant." + e.getKey() + " must be a string, number or boolean");
          }
        });
      }
    }

    List<Document> documents = new ArrayList<>();
    JsonNode docs = root.get("documents");
    if (docs == null || !docs.isArray()) {
      problems.add("documents must be an array");
    } else if (docs.isEmpty()) {
      problems.add("documents must list at least one document");
    } else {
      Set<String> ids = new HashSet<>();
      for (int i = 0; i < docs.size(); i++) {
        Document d = loadDocument(dir, docs.get(i), "documents[" + i + "]", ids, problems);
        if (d != null) {
          documents.add(d);
        }
      }
    }

    if (!problems.isEmpty()) {
      throw new PacketValidationException(problems);
    }
    return new Packet(packetId, pluginId, asOfDate, attributes, documents);
  }

  private static Document loadDocument(Path dir, JsonNode node, String path, Set<String> ids, List<String> problems) {
    if (node == null || !node.isObject()) {
      problems.add(path + " must be an object");
      return null;
    }
    int before = problems.size();
    String documentId = requiredText(node, "documentId", path, problems);
    String type = requiredText(node, "type", path, problems);
    String fileName = requiredText(node, "file", path, problems);
    if (documentId != null && !ids.add(documentId)) {
      problems.add(path + ".documentId is a duplicate: " + documentId);
    }
    if (problems.size() > before) {
      return null;
    }
    Path file = dir.resolve(fileName).normalize();
    if (!file.startsWith(dir)) {
      problems.add(path + ".file points outside the packet folder: " + fileName);
      return null;
    }
    if (!Files.isRegularFile(file)) {
      problems.add(path + ".file does not exist: " + fileName);
      return null;
    }
    var extractor = TextExtractors.forFile(file);
    if (extractor.isEmpty()) {
      problems.add(path + ".file has an unsupported type (use .pdf, .txt or .md): " + fileName);
      return null;
    }
    try {
      List<Page> pages = extractor.get().extract(file);
      return new Document(documentId, type, fileName, pages);
    } catch (IOException | RuntimeException e) {
      problems.add(path + ".file could not be read: " + fileName + " (" + e.getMessage() + ")");
      return null;
    }
  }

  private static String requiredText(JsonNode node, String field, List<String> problems) {
    return requiredText(node, field, null, problems);
  }

  private static String requiredText(JsonNode node, String field, String path, List<String> problems) {
    JsonNode v = node.get(field);
    String name = path == null ? field : path + "." + field;
    if (v == null || !v.isTextual() || v.asText().isBlank()) {
      problems.add(name + " is required and must be a non-empty string");
      return null;
    }
    return v.asText();
  }
}
