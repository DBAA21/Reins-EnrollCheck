package org.enrollcheck.core.store;

import org.enrollcheck.core.model.ReviewReport;

/**
 * Where a finished session's report goes (FR-22): the review store in the web app, a report.json file in the CLI.
 * Blocking; the session calls it on the blocking dispatcher.
 */
public interface ReportSink {

  /** Saves the report; answers where it went (a file path, or {@code report:<sessionId>}). */
  String write(OrgId orgId, ReviewReport report) throws java.io.IOException;
}
