package org.enrollcheck.core.requirements;

import org.enrollcheck.api.RequirementsException;
import org.enrollcheck.api.internal.RequirementsLoader;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import org.enrollcheck.api.ApplicantField;
import org.enrollcheck.api.AppliesWhen;
import org.enrollcheck.api.RequirementSet;
import org.enrollcheck.core.testkit.FakePlugin;
import org.junit.jupiter.api.Test;

class RequirementsLoaderTest {

  private static RequirementSet load(String yaml) {
    return new RequirementsLoader().load(
        new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)), "requirements.yaml");
  }

  @Test
  void parsesTheSchema() {
    RequirementSet set = new FakePlugin().requirements();

    assertThat(set.pluginId()).isEqualTo("fake-permit");
    assertThat(set.documentTypes()).hasSize(3);
    var fp02 = set.requirement("FP-02").orElseThrow();
    assertThat(fp02.appliesWhen()).isEqualTo(new AppliesWhen.AttributeEquals("visitor", "yes"));
    var fp03 = set.requirement("FP-03").orElseThrow();
    assertThat(fp03.checks()).extracting(c -> c.kind()).containsExactly("presence", "signature");
    assertThat(fp03.checks().get(1).params()).containsEntry("field", "holderSignature");
    assertThat(fp03.citations()).containsExactly("permit-rules#section-3-requests");
  }

  @Test
  void deadlineParametersKeepTheirTypes() {
    var set = load("""
        plugin: p
        documentTypes: [ { id: t, label: T, fields: [d] } ]
        requirements:
          - id: R-1
            description: d
            documentType: t
            checks:
              - deadline: { field: d, within: 3, unit: businessDays, after: startDate }
            citations: [ c#1 ]
        """);
    var params = set.requirements().get(0).checks().get(0).params();
    assertThat(params).containsEntry("within", 3L).containsEntry("unit", "businessDays");
    assertThat(set.requirements().get(0).appliesWhen()).isInstanceOf(AppliesWhen.Always.class);
  }

  @Test
  void errorsNameTheFileAndYamlPath() {
    assertThatThrownBy(() -> load("""
        plugin: p
        documentTypes: [ { id: t, label: T, fields: [] } ]
        requirements:
          - id: R-1
            description: d
            documentType: t
            checks: [ presence, { expires: { field: x } } ]
            citations: [ c#1 ]
          - id: R-2
            description: d
            documentType: nope
            appliesWhen: sometimes
            checks: [ presence ]
            citations: []
        """))
        .isInstanceOfSatisfying(RequirementsException.class, e -> assertThat(e.problems()).containsExactlyInAnyOrder(
            "requirements.yaml: requirements[0].checks[1]: unknown check kind 'expires'",
            "requirements.yaml: requirements[1].documentType: unknown document type 'nope'",
            "requirements.yaml: requirements[1].appliesWhen: must be 'always' or { attribute: <name>, equals: <value> }",
            "requirements.yaml: requirements[1].citations: must not be empty"));
  }

  @Test
  void checkParametersAreValidatedPerKind() {
    assertThatThrownBy(() -> load("""
        plugin: p
        documentTypes:
          - { id: t, label: T, fields: [d, sig] }
          - { id: u, label: U, fields: [name] }
        requirements:
          - id: R-1
            description: d
            documentType: t
            checks:
              - presence: { anyOf: [u, nope] }
              - signature: { field: other }
              - expiry: { field: d, validFor: 0, unit: weeks }
              - deadline: { field: d, within: 3, unit: hours }
              - consistency: { fields: [missingField] }
              - signature: { field: sig, extra: 1 }
            citations: [ c#1 ]
        """))
        .isInstanceOfSatisfying(RequirementsException.class, e -> assertThat(e.problems()).containsExactlyInAnyOrder(
            "requirements.yaml: requirements[0].checks[0].presence.anyOf: unknown document type 'nope'",
            "requirements.yaml: requirements[0].checks[0].presence.anyOf: must include the requirement's document type 't'",
            "requirements.yaml: requirements[0].checks[1].signature.field: 'other' is not a field of document type 't'",
            "requirements.yaml: requirements[0].checks[2].expiry.validFor: required, a whole number >= 1",
            "requirements.yaml: requirements[0].checks[2].expiry.unit: must be one of [days, months, years]",
            "requirements.yaml: requirements[0].checks[3].deadline.unit: must be one of [businessDays, days]",
            "requirements.yaml: requirements[0].checks[3].deadline.after: required, an applicant attribute or a field of t",
            "requirements.yaml: requirements[0].checks[4].consistency.fields: no document type has a field 'missingField'",
            "requirements.yaml: requirements[0].checks[5].signature.extra: unknown parameter (allowed: field)"));
  }

  @Test
  void listParametersAreParsed() {
    var set = load("""
        plugin: p
        documentTypes: [ { id: t, label: T, fields: [a, b] }, { id: u, label: U, fields: [a] } ]
        requirements:
          - id: R-1
            description: d
            documentType: t
            checks:
              - presence: { anyOf: [t, u] }
              - consistency: { fields: [a, b] }
            citations: [ c#1 ]
        """);
    var checks = set.requirements().get(0).checks();
    assertThat(checks.get(0).params()).containsEntry("anyOf", java.util.List.of("t", "u"));
    assertThat(checks.get(1).params()).containsEntry("fields", java.util.List.of("a", "b"));
  }

  @Test
  void invalidYamlIsReported() {
    assertThatThrownBy(() -> load("plugin: [unclosed"))
        .isInstanceOf(RequirementsException.class)
        .hasMessageContaining("requirements.yaml: not valid YAML");
  }

  private static final String TAIL = """
      documentTypes: [ { id: t, label: T, fields: [d] } ]
      requirements:
        - { id: R-1, description: d, documentType: t, checks: [ presence ], citations: [ c#1 ] }
      """;

  @Test
  void parsesTheDisplayNameAndTheApplicantForm() {
    var set = load("""
        plugin: p
        displayName: Permit requests (example)
        applicantFields:
          - { id: holderName, label: Holder name, type: text, required: true }
          - { id: startDate, label: First day, type: date }
          - { id: visitor, label: Visitor, type: choice, options: [ "yes", "no" ] }
          - { id: email, label: Email, type: email, required: true }
        """ + TAIL);
    assertThat(set.displayName()).isEqualTo("Permit requests (example)");
    assertThat(set.applicantFields()).extracting(f -> f.id(), f -> f.type(), f -> f.required()).containsExactly(
        org.assertj.core.groups.Tuple.tuple("holderName", ApplicantField.Type.TEXT, true),
        org.assertj.core.groups.Tuple.tuple("startDate", ApplicantField.Type.DATE, false),
        org.assertj.core.groups.Tuple.tuple("visitor", ApplicantField.Type.CHOICE, false),
        org.assertj.core.groups.Tuple.tuple("email", ApplicantField.Type.EMAIL, true));
    assertThat(set.applicantFields().get(2).options()).containsExactly("yes", "no");
  }

  @Test
  void displayNameAndApplicantFormAreOptional() {
    var set = load("plugin: p\n" + TAIL);
    assertThat(set.displayName()).isEqualTo("p");
    assertThat(set.applicantFields()).isEmpty();
  }

  @Test
  void applicantFieldErrorsNameTheYamlPath() {
    assertThatThrownBy(() -> load("""
        plugin: p
        displayName: ""
        applicantFields:
          - { id: a, label: A, type: number }
          - { id: b, label: B, type: choice }
          - { id: c, label: C, type: text, options: [ x ] }
          - { id: a, label: A again, type: text, required: maybe }
          - { label: No id, type: text }
        """ + TAIL))
        .isInstanceOfSatisfying(RequirementsException.class, e -> assertThat(e.problems()).containsExactlyInAnyOrder(
            "requirements.yaml: displayName: required, must be a non-empty string",
            "requirements.yaml: applicantFields[0].type: must be one of text, date, choice, email",
            "requirements.yaml: applicantFields[1].options: a choice needs a non-empty list of options",
            "requirements.yaml: applicantFields[2].options: only a choice has options",
            "requirements.yaml: applicantFields[3].required: must be true or false",
            "requirements.yaml: applicantFields[3].id: duplicate applicant field 'a'",
            "requirements.yaml: applicantFields[4].id: required, must be a non-empty string"));
  }

  @Test
  void unquotedYesAndNoOptionsGetAQuotingHint() {
    assertThatThrownBy(() -> load("""
        plugin: p
        applicantFields:
          - { id: visitor, label: Visitor, type: choice, options: [ yes, no ] }
        """ + TAIL))
        .isInstanceOfSatisfying(RequirementsException.class, e -> assertThat(e.problems()).containsExactly(
            "requirements.yaml: applicantFields[0].options[0]: must be a string"
                + " (YAML reads yes, no, on, off, true and false as booleans: quote them)",
            "requirements.yaml: applicantFields[0].options[1]: must be a string"
                + " (YAML reads yes, no, on, off, true and false as booleans: quote them)"));
  }

  /** FR-29: sensitive fields are marked by kind; an unknown field or kind is an error. */
  @Test
  void sensitiveFieldsAreMarkedByKind() {
    var set = load("""
        plugin: p
        applicantFields:
          - { id: holderDob, label: Date of birth, type: date }
        sensitiveFields: { holderDob: dob, d: health }
        """ + TAIL);
    assertThat(set.sensitivity("holderDob")).contains(org.enrollcheck.api.SensitiveKind.DOB);
    assertThat(set.sensitivity("d")).contains(org.enrollcheck.api.SensitiveKind.HEALTH);
    assertThat(set.sensitivity("other")).isEmpty();
    assertThat(load("plugin: p\n" + TAIL).sensitiveFields()).isEmpty();
    assertThatThrownBy(() -> load("plugin: p\nsensitiveFields: { nope: dob, d: secret }\n" + TAIL))
        .isInstanceOfSatisfying(RequirementsException.class, e -> assertThat(e.problems()).containsExactlyInAnyOrder(
            "requirements.yaml: sensitiveFields.nope: not an applicant field or a document field",
            "requirements.yaml: sensitiveFields.d: must be ssn, dob or health"));
  }

  @Test
  void theApplicantRoleIsOptional() {
    assertThat(load("plugin: p\napplicantRole: Member\n" + TAIL).applicantRole()).isEqualTo("Member");
    assertThat(load("plugin: p\n" + TAIL).applicantRole()).isNull();
    assertThatThrownBy(() -> load("plugin: p\napplicantRole: ''\n" + TAIL))
        .isInstanceOfSatisfying(RequirementsException.class, e -> assertThat(e.problems()).containsExactly(
            "requirements.yaml: applicantRole: required, must be a non-empty string"));
  }
}
