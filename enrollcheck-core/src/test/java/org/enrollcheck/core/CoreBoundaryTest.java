package org.enrollcheck.core;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * NFR-10 and the architecture rules in CLAUDE.md: the core has no plugin dependency, no classic
 * actors, no direct Claude SDK use outside the llm package, and no domain vocabulary (nor has the
 * plugin API).
 */
class CoreBoundaryTest {

  /** Case-insensitive. "child" only as a whole word: Akka's getChildren and "children" are fine. */
  static final Pattern DOMAIN_TERMS = Pattern.compile(
      "daycare|childcare|child care|\\bchild\\b|immuniz|vaccin|\\bEEC\\b|\\bCMR\\b|\\bI-9\\b|\\bW-4\\b|\\bM-4\\b"
          + "|PFML|DFML|onboarding|employee|employer|physician|pediatric|clinician|USCIS",
      Pattern.CASE_INSENSITIVE);

  private static final JavaClasses CORE = new ClassFileImporter()
      .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
      .importPackages("org.enrollcheck.core");

  /**
   * DS-07: core code reaches files only through FileStore. The exceptions are the FileStore's local adapter and the
   * folder-and-file adapters the CLI and the tests use (packet folders, JSONL audit logs, report.json, the outbox
   * folder, the output-dir setting). The web app uses none of them for organization data: it passes store-backed
   * sinks and reads uploads through FileStore (WebBoundaryTest checks web code).
   */
  static final java.util.Set<String> FILE_ADAPTERS = java.util.Set.of(
      "org.enrollcheck.core.files.LocalFileStore",
      "org.enrollcheck.core.config.EnrollCheckSettings",
      "org.enrollcheck.core.packet.ManifestLoader",
      "org.enrollcheck.core.packet.TextExtractors",
      "org.enrollcheck.core.packet.DocumentTextExtractor",
      "org.enrollcheck.core.packet.PlainTextExtractor",
      "org.enrollcheck.core.packet.PdfTextExtractor",
      "org.enrollcheck.core.report.JsonlAuditSink",
      "org.enrollcheck.core.report.ReportWriter",
      "org.enrollcheck.core.report.ApprovalAudit",
      "org.enrollcheck.core.report.TrajectoryAppender",
      "org.enrollcheck.core.action.OutboxExecutor",
      "org.enrollcheck.core.actors.TrajectoryLogger",
      "org.enrollcheck.core.actors.TrajectoryLogger$SingleFileSink",
      "org.enrollcheck.core.actors.SessionDeps");

  @Test
  void coreReachesFilesOnlyThroughTheFileStoreOrTheListedFileAdapters() {
    noClasses().that(new com.tngtech.archunit.base.DescribedPredicate<com.tngtech.archunit.core.domain.JavaClass>(
            "are not listed file adapters") {
          @Override
          public boolean test(com.tngtech.archunit.core.domain.JavaClass c) {
            return !FILE_ADAPTERS.contains(c.getName());
          }
        })
        .should().dependOnClassesThat().resideInAPackage("java.nio.file..")
        .orShould().dependOnClassesThat().belongToAnyOf(java.io.File.class, java.io.FileInputStream.class,
            java.io.FileOutputStream.class)
        .check(CORE);
  }

  /** LM-01, LM-08: outbound HTTP to model servers only from the llm package (its adapters and the connection test). */
  @Test
  void outboundHttpOnlyInTheLlmPackage() {
    noClasses().that().resideOutsideOfPackage("org.enrollcheck.core.llm..")
        .should().dependOnClassesThat().resideInAPackage("java.net.http..")
        .check(CORE);
  }

  /** DR-09: crypto keys and ciphers only inside the EncryptionService adapter. */
  @Test
  void cryptoOnlyInEncryptionService() {
    noClasses().that().resideOutsideOfPackage("org.enrollcheck.core.secrets..")
        .should().dependOnClassesThat().resideInAPackage("javax.crypto..")
        .check(CORE);
  }

  /** DR-10: no SMTP or email SDK outside the Notifier adapter. */
  @Test
  void noMailSdkOutsideNotifier() {
    noClasses().that().resideOutsideOfPackage("org.enrollcheck.core.notify..")
        .should().dependOnClassesThat().resideInAnyPackage("jakarta.mail..", "javax.mail..",
            "org.springframework.mail..", "software.amazon.awssdk.services.ses..", "com.sendgrid..")
        .check(CORE);
  }

  @Test
  void coreDoesNotDependOnPlugins() {
    noClasses().that().resideInAPackage("org.enrollcheck.core..")
        .should().dependOnClassesThat().resideInAPackage("org.enrollcheck.plugin..")
        .check(CORE);
  }

  @Test
  void noClassicActors() {
    noClasses().should().dependOnClassesThat().haveFullyQualifiedName("akka.actor.AbstractActor")
        .orShould().dependOnClassesThat().haveFullyQualifiedName("akka.actor.UntypedAbstractActor")
        .orShould().dependOnClassesThat().haveFullyQualifiedName("akka.actor.Props")
        .check(CORE);
  }

  @Test
  void onlyTheLlmPackageTouchesTheClaudeSdk() {
    noClasses().that().resideOutsideOfPackage("org.enrollcheck.core.llm..")
        .should().dependOnClassesThat().resideInAPackage("com.anthropic..")
        .check(CORE);
  }

  @Test
  void coreSourceHasNoDomainVocabulary() throws IOException {
    assertThat(domainTerms(locateCoreMain())).as("domain terms in enrollcheck-core/src/main").isEmpty();
  }

  /** The plugin API is shared by every plugin, so it is held to the same rule (NFR-10). */
  @Test
  void pluginApiSourceHasNoDomainVocabulary() throws IOException {
    Path api = locateCoreMain().toAbsolutePath().getParent().getParent().resolveSibling("enrollcheck-plugin-api")
        .resolve("src/main");
    assertThat(api.resolve("java/org/enrollcheck/api")).isDirectory();
    assertThat(domainTerms(api)).as("domain terms in enrollcheck-plugin-api/src/main").isEmpty();
  }

  private static List<String> domainTerms(Path src) throws IOException {
    List<String> hits = new ArrayList<>();
    try (Stream<Path> files = Files.walk(src)) {
      for (Path f : files.filter(Files::isRegularFile).toList()) {
        List<String> lines = Files.readAllLines(f);
        for (int i = 0; i < lines.size(); i++) {
          var m = DOMAIN_TERMS.matcher(lines.get(i));
          if (m.find()) {
            hits.add(src.relativize(f) + ":" + (i + 1) + ": " + m.group());
          }
        }
      }
    }
    return hits;
  }

  @Test
  void denyListCatchesDomainTerms() {
    assertThat(DOMAIN_TERMS.matcher("checks the Form I-9 section").find()).isTrue();
    assertThat(DOMAIN_TERMS.matcher("immunization record").find()).isTrue();
    assertThat(DOMAIN_TERMS.matcher("ctx.getChildren() and child actors").find()).isTrue();
    assertThat(DOMAIN_TERMS.matcher("ctx.getChildren()").find()).isFalse();
  }

  private static Path locateCoreMain() {
    for (Path p : List.of(Path.of("src/main"), Path.of("enrollcheck-core/src/main"))) {
      if (Files.isDirectory(p.resolve("java/org/enrollcheck/core"))) {
        return p;
      }
    }
    throw new IllegalStateException("cannot find enrollcheck-core/src/main from " + Path.of("").toAbsolutePath());
  }

  /** LM-01: no provider SDK outside its adapter class; everything else goes through LlmClient. */
  @Test
  void theProviderSdkIsUsedOnlyInItsAdapter() {
    // The adapter and its own nested classes (lambdas, records) may use the SDK; nothing else.
    noClasses().that().haveNameNotMatching("org\\.enrollcheck\\.core\\.llm\\.AnthropicLlmClient(\\$.*)?")
        .should().dependOnClassesThat().resideInAPackage("com.anthropic..")
        .check(CORE);
  }
}
