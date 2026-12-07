package org.enrollcheck.web;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** NFR-10 and UI-11 for the web layer: no plugin dependency and no domain vocabulary, like the core. */
class WebBoundaryTest {

  /** The same deny-list as the core's CoreBoundaryTest. */
  static final Pattern DOMAIN_TERMS = Pattern.compile(
      "daycare|childcare|child care|\\bchild\\b|immuniz|vaccin|\\bEEC\\b|\\bCMR\\b|\\bI-9\\b|\\bW-4\\b|\\bM-4\\b"
          + "|PFML|DFML|onboarding|employee|employer|physician|pediatric|clinician|USCIS",
      Pattern.CASE_INSENSITIVE);

  @Test
  void webDoesNotDependOnPlugins() {
    noClasses().that().resideInAPackage("org.enrollcheck.web..")
        .should().dependOnClassesThat().resideInAPackage("org.enrollcheck.plugin..")
        .check(new ClassFileImporter().withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages("org.enrollcheck.web"));
  }

  @Test
  void webSourceHasNoDomainVocabulary() throws Exception {
    Path src = Path.of("src/main");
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
    assertThat(hits).as("domain terms in enrollcheck-web/src/main").isEmpty();
  }

  private static final com.tngtech.archunit.core.domain.JavaClasses WEB = new ClassFileImporter()
      .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS).importPackages("org.enrollcheck.web");

  /**
   * TI-01: web controllers reach data only through the org-scoped layer (PacketRepository and the org-scoped
   * methods of the user and organization stores), never through a store implementation or the raw packet stores.
   */
  @Test
  void controllersReachDataOnlyThroughOrgScopedStores() {
    noClasses().that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
        .should().dependOnClassesThat().resideInAPackage("org.enrollcheck.store..")
        .orShould().dependOnClassesThat().haveSimpleNameStartingWith("InMemory")
        .orShould().dependOnClassesThat().belongToAnyOf(org.enrollcheck.core.store.PacketStore.class,
            org.enrollcheck.core.store.ReviewStore.class, org.enrollcheck.core.store.AuditStore.class,
            org.enrollcheck.core.store.OutboxStore.class, org.enrollcheck.core.files.FileStore.class)
        .check(WEB);
  }

  /**
   * Review finding 11, TI-01: controllers reach organization knowledge only through the org-scoped KnowledgeRepository
   * and KnowledgeService, never the indexer's cross-organization queue, a store implementation or the files.
   */
  @Test
  void controllersNeverReachTheIndexingQueueOrPolicyStoresDirectly() {
    noClasses().that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
        .should().dependOnClassesThat().belongToAnyOf(org.enrollcheck.core.store.PolicyJobs.class,
            org.enrollcheck.store.PgPolicyJobs.class, org.enrollcheck.store.PgPolicyStore.class,
            org.enrollcheck.core.store.InMemoryPolicyData.class, org.enrollcheck.core.store.PolicyStore.class,
            org.enrollcheck.core.files.FileStore.class, org.enrollcheck.core.knowledge.PolicyIndex.class)
        .check(WEB);
  }

  /** KR-05, review finding 15: the web app never writes the shared regulations; only the ingest command does. */
  @Test
  void webNeverIngestsSharedRegulations() {
    noClasses().should().dependOnClassesThat().belongToAnyOf(org.enrollcheck.core.knowledge.CorpusIngestor.class)
        .check(WEB);
  }

  /** DS-07: web code reaches files only through the FileStore; only its settings name the data folder. */
  /** DR-09, DR-10: web code holds no cipher and sends no mail; those go through EncryptionService and Notifier. */
  @Test
  void webCodeHasNoCryptoAndNoMail() {
    noClasses().should().dependOnClassesThat().resideInAnyPackage("javax.crypto..", "jakarta.mail..", "javax.mail..",
            "org.springframework.mail..")
        .check(WEB);
  }

  @Test
  void webCodeReachesFilesOnlyThroughTheFileStore() {
    noClasses().that().doNotHaveSimpleName("WebSettings").and().doNotHaveSimpleName("StoreConfig")
        .should().dependOnClassesThat().resideInAPackage("java.nio.file..")
        .orShould().dependOnClassesThat().belongToAnyOf(java.io.File.class, java.io.FileInputStream.class,
            java.io.FileOutputStream.class)
        .check(WEB);
  }
}
