package org.enrollcheck.core.spi;

/** One field value the Reviewer extracted, with the page and quote it came from. Value may be null. */
public record ExtractedField(String value, Integer page, String quote) {}
