package org.enrollcheck.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.enrollcheck.web.KnowledgeTestSupport.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;

/** KL-06, TI-07: the platform admin sees the installed checklists and their shared-regulation status, nothing per org. */
@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext
class PlatformPluginsApiTest {

  @Autowired MockMvc mvc;

  @Test
  void thePlatformAdminSeesEveryChecklistWithItsSharedRegulations() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    var root = k.signIn("platform-admin@example.org", "test-only-platform-admin");
    JsonNode plugins = json(mvc.perform(get("/api/platform/plugins").session(root)).andExpect(status().isOk()));
    assertThat(plugins.findValuesAsText("pluginId")).contains("library-card", "daycare-ma", "onboarding-ma");
    for (JsonNode p : plugins) {
      List<String> fields = new ArrayList<>();
      p.fieldNames().forEachRemaining(fields::add);
      // TI-07: shared data only; no organization or count of an organization's documents.
      assertThat(fields).containsExactlyInAnyOrder("pluginId", "displayName", "version", "sharedPassageCount",
          "ingest");
      assertThat(p.get("version").asText()).isEqualTo("dev");
      assertThat(p.get("sharedPassageCount").asLong()).isPositive();
      assertThat(p.get("ingest").get("status").asText()).isEqualTo("READY");
      assertThat(p.get("ingest").has("finishedAt")).isTrue();
      assertThat(p.get("ingest").has("error")).isFalse();
    }
  }

  @Test
  void onlyThePlatformAdminReachesIt() throws Exception {
    var k = new KnowledgeTestSupport(mvc);
    mvc.perform(get("/api/platform/plugins").session(k.signIn("alex@example.org", KnowledgeTestSupport.SEED)))
        .andExpect(status().isForbidden());
    mvc.perform(get("/api/platform/plugins").session(k.signIn("dana@example.org", KnowledgeTestSupport.SEED)))
        .andExpect(status().isForbidden());
  }
}
