package com.aishop.backend.service.ai;

import java.text.Normalizer;
import java.util.Locale;
import java.util.regex.Pattern;

public final class TextNormalizer {

  private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");

  private TextNormalizer() {}

  public static String normalize(String value) {
    String lower = (value == null ? "" : value).toLowerCase(Locale.ROOT).replace('đ', 'd');
    return COMBINING_MARKS.matcher(Normalizer.normalize(lower, Normalizer.Form.NFD)).replaceAll("");
  }
}
