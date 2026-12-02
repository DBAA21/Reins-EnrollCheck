package org.enrollcheck.core.llm;

import static org.assertj.core.api.Assertions.assertThat;

import org.enrollcheck.core.util.Json;
import org.junit.jupiter.api.Test;

class SchemaValidatorTest {

  @Test
  void reportsProblemsAndAcceptsValidInput() throws Exception {
    var schema = Json.mapper().readTree("""
        { "type": "object", "required": ["a"], "additionalProperties": false,
          "properties": { "a": { "type": "integer", "minimum": 1 } } }
        """);

    assertThat(SchemaValidator.validate(schema, Json.mapper().readTree("{\"a\": 2}"))).isEmpty();
    assertThat(SchemaValidator.validate(schema, Json.mapper().readTree("{\"a\": 0, \"b\": 1}"))).hasSize(2);
    assertThat(SchemaValidator.validate(schema, Json.mapper().readTree("{}")))
        .singleElement().asString().contains("a");
  }
}
