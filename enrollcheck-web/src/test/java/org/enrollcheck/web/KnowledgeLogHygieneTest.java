package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/**
 * DR-07 for background indexing (review finding 15): the policy indexer's log lines, written outside any request,
 * still carry the organization's id, and no log line holds a policy document's text.
 */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
@ExtendWith(OutputCaptureExtension.class)
class KnowledgeLogHygieneTest {

  @Autowired MockMvc mvc;
  @Autowired org.springframework.core.env.Environment environment;

  @Test
  void indexingLogsNameTheOrganizationAndNeverTheText(CapturedOutput output) throws Exception {
    var context = (ch.qos.logback.classic.LoggerContext) org.slf4j.LoggerFactory.getILoggerFactory();
    if (context.getObject(org.springframework.core.env.Environment.class.getName()) == null) {
      context.putObject(org.springframework.core.env.Environment.class.getName(), environment);
    }
    var encoder = new org.springframework.boot.logging.logback.StructuredLogEncoder();
    encoder.setContext(context);
    encoder.setFormat("logstash");
    encoder.start();
    var buffer = new ByteArrayOutputStream();
    var appender = new ch.qos.logback.core.OutputStreamAppender<ch.qos.logback.classic.spi.ILoggingEvent>();
    appender.setContext(context);
    appender.setEncoder(encoder);
    appender.setOutputStream(buffer);
    appender.start();
    var root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    root.addAppender(appender);

    String marker = "POLICYMARKER" + UUID.randomUUID().toString().replace("-", "");
    var k = new KnowledgeTestSupport(mvc);
    var admin = k.organization("Log org", "lou@log-org.example");
    String orgId = json(mvc.perform(get("/api/me").session(admin))).get("organization").get("orgId").asText();
    try {
      k.readyPolicy(admin, "library-card", "rules.md", "# Rules\nProof of address: " + marker);
      var pdf = new ByteArrayOutputStream();
      try (PDDocument doc = new PDDocument()) {
        doc.addPage(new PDPage());
        doc.save(pdf);
      }
      String failed = json(mvc.perform(multipart("/api/admin/knowledge").session(admin)
              .file(new MockMultipartFile("files", "scan.pdf", "application/pdf", pdf.toByteArray()))
              .param("pluginId", "library-card")).andExpect(status().isAccepted())).get(0).get("documentId").asText();
      k.awaitDocument(admin, failed, "FAILED");
      Thread.sleep(200);
    } finally {
      root.detachAppender(appender);
      appender.stop();
    }
    String jsonLogs = buffer.toString(StandardCharsets.UTF_8);
    assertThat(output.getAll() + jsonLogs).doesNotContain(marker);
    List<JsonNode> indexer = new ArrayList<>();
    for (String line : jsonLogs.split("\\R")) {
      if (line.startsWith("{") && line.contains("policy document indexing failed")) {
        indexer.add(Json.mapper().readTree(line));
      }
    }
    assertThat(indexer).as("the indexer's failure line").isNotEmpty()
        .allSatisfy(j -> assertThat(j.path("orgId").asText()).isEqualTo(orgId));
  }
}
