package org.enrollcheck.core.spi;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class DateValuesTest {

  @ParameterizedTest
  @ValueSource(strings = {"2021-03-04", "3/4/2021", "03/04/2021", "March 4, 2021", "march 4, 2021", "Mar 4, 2021",
      "4 March 2021", " March  4, 2021. "})
  void readsCommonFormats(String text) {
    assertThat(DateValues.parse(text)).contains(LocalDate.of(2021, 3, 4));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  ", "2/30/2021", "13/1/2021", "last spring", "2021"})
  void rejectsImpossibleOrUnknown(String text) {
    assertThat(DateValues.parse(text)).isEmpty();
  }

  @Test
  void nullIsEmpty() {
    assertThat(DateValues.parse(null)).isEmpty();
  }
}
