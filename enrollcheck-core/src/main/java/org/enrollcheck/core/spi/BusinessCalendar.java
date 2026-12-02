package org.enrollcheck.core.spi;

import java.time.DayOfWeek;
import java.time.LocalDate;

/** Business-day rules for deadline math such as "3 business days" (SPEC section 4). */
public interface BusinessCalendar {

  boolean isBusinessDay(LocalDate date);

  /**
   * Monday to Friday. Federal holidays are added with the deadline check in M2, when the dates
   * are confirmed from the corpus.
   */
  static BusinessCalendar usFederal() {
    return date -> date.getDayOfWeek() != DayOfWeek.SATURDAY && date.getDayOfWeek() != DayOfWeek.SUNDAY;
  }
}
