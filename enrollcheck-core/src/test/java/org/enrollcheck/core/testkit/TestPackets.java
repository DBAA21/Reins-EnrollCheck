package org.enrollcheck.core.testkit;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.enrollcheck.core.model.Document;
import org.enrollcheck.core.model.Packet;
import org.enrollcheck.core.model.Page;

/** Builds in-memory packets for tests. */
public final class TestPackets {

  private final String packetId;
  private String pluginId = FakePlugin.ID;
  private LocalDate asOf = LocalDate.of(2026, 9, 1);
  private final Map<String, String> attributes = new LinkedHashMap<>();
  private final List<Document> documents = new ArrayList<>();

  private TestPackets(String packetId) {
    this.packetId = packetId;
  }

  public static TestPackets packet(String packetId) {
    return new TestPackets(packetId);
  }

  public TestPackets plugin(String id) {
    this.pluginId = id;
    return this;
  }

  public TestPackets asOf(LocalDate date) {
    this.asOf = date;
    return this;
  }

  public TestPackets attribute(String name, String value) {
    attributes.put(name, value);
    return this;
  }

  public TestPackets document(String documentId, String type, String... pageTexts) {
    List<Page> pages = new ArrayList<>();
    for (int i = 0; i < pageTexts.length; i++) {
      pages.add(new Page(i + 1, pageTexts[i]));
    }
    documents.add(new Document(documentId, type, documentId + ".txt", pages));
    return this;
  }

  public Packet build() {
    return new Packet(packetId, pluginId, asOf, attributes, documents);
  }

  /** A packet with every document FP-01 and FP-03 need; FP-02 doesn't apply (not a visitor). */
  public static Packet complete() {
    return packet("p-complete")
        .document("d1", "request_form", "Holder: Alex Sample\nSigned: Alex Sample")
        .document("d2", "id_proof", "Name: Alex Sample")
        .build();
  }

  /** Like {@link #complete()} but without the proof of identity, so FP-01 is MISSING. */
  public static Packet missingIdProof() {
    return packet("p-missing")
        .document("d1", "request_form", "Holder: Alex Sample\nSigned: Alex Sample")
        .build();
  }
}
