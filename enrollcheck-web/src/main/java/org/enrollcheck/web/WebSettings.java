package org.enrollcheck.web;

import java.nio.file.Path;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * The web app's own settings ({@code enrollcheck.web.*}); the review settings stay in the core's
 * application.conf.
 *
 * @param dataDir packets, uploads, reports and audit logs (git-ignored, NFR-08)
 * @param llm {@code fake} (offline, the default) or {@code claude} (needs ANTHROPIC_API_KEY)
 * @param accept file types an upload may contain (UI-02)
 * @param maxFileBytes the largest single document
 * @param maxPacketBytes the largest packet, all documents together
 */
@ConfigurationProperties("enrollcheck.web")
public record WebSettings(
    @DefaultValue("data") Path dataDir,
    @DefaultValue("fake") String llm,
    @DefaultValue({".pdf", ".txt", ".md", ".zip"}) List<String> accept,
    @DefaultValue("10485760") long maxFileBytes,
    @DefaultValue("52428800") long maxPacketBytes) {

  public WebSettings {
    accept = List.copyOf(accept);
    // DR-13: every accepted type must be one the content check knows, or its uploads would all be refused.
    var unknown = accept.stream().filter(e -> !UploadInspector.SUPPORTED.contains(e)).toList();
    if (!unknown.isEmpty()) {
      throw new IllegalArgumentException("enrollcheck.web.accept lists " + unknown + ", but uploads can only be "
          + "checked by content for " + new java.util.TreeSet<>(UploadInspector.SUPPORTED) + ".");
    }
  }
}
