package com.aishop.backend.service.ai.catalog;

import com.aishop.backend.service.ai.TextNormalizer;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class CatalogQueryParser {

  private static final List<String> CART_OR_ORDER_WORDS =
      List.of("korp", "narudz", "kupio", "kupila", "dodaj", "dodati", "ubaci", "ukloni", "izbaci");

  private static final List<String> CATALOG_WORDS =
      List.of(
          "proizvod",
          "artik",
          "katalog",
          "ponud",
          "prodaj",
          "laptop",
          "notebook",
          "thinkpad",
          "telefon",
          "mobitel",
          "slusalic",
          "tastatur",
          "racunar");

  private static final List<String> ASKING_WORDS =
      List.of(
          "imate",
          "imas",
          "ima li",
          "imamo li",
          "trazim",
          "preporuc",
          "pokazi",
          "prikazi",
          "izlistaj",
          "nabroj",
          "dostupn",
          "koliko kost",
          "koje proizvode",
          "sta imate",
          "sta prodajete",
          "sta nudite",
          "do ",
          "ispod ",
          "kupiti",
          "najjeftin",
          "najskuplj",
          "sortir");

  private static final List<String> STANDALONE_CATALOG_QUESTIONS =
      List.of("sta imate u ponudi", "sta prodajete", "sta nudite");

  private static final List<CategoryPattern> CATEGORIES =
      List.of(
          new CategoryPattern("laptop", "laptop|laptopi|laptopa|laptope|notebook|thinkpad"),
          new CategoryPattern("telefon", "telefon|telefoni|telefona|mobitel|mobiteli"),
          new CategoryPattern("slusalic", "slusalice|slusalica"),
          new CategoryPattern("tastatur", "tastatura|tastature|tastaturu"),
          new CategoryPattern("mis", "mis|misevi|misa|miseve|miseva|misu|misem|misevima"));

  private static final String MAX_PRICE_PREFIX =
      "(?:do|za|imam|budzet(?: je)?|ispod|manje od|najvise|max(?:imalno)?)";
  private static final String MIN_PRICE_PREFIX = "(?:od|iznad|min(?:imalno)?)";
  private static final Pattern PRICE_AFTER_CART_NEGATION =
      Pattern.compile(
          "^\\s*(?:ne|nemoj|nemojte)\\b[^,;.!?\\r\\n]*\\b(?:korpa|korpu|korpi|korpe)\\b"
              + "[^,;.!?\\r\\n]*[,;.!?\\r\\n]+\\s*(?:samo\\s+)?"
              + "(?:me\\s+zanima\\s+cijena|(?:koja\\s+je\\s+)?cijena|koliko\\s+ko[šs]ta)"
              + "\\s+([^,;.!?\\r\\n]+)[.!?]*\\s*$",
          Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);

  private static final Pattern RESERVE_CLAUSE =
      Pattern.compile(
          "\\b(?:(?:a|i)\\s+)?(?:da\\s+)?(?:mi\\s+)?(?:ostane|ostanu|preostane|ostaje|ostalo)\\b"
              + "|\\b(?:a\\s+)?da\\s+(?:mogu\\s+)?(?:kupim|kupiti|uzmem|uzeti|priustim)\\s+(?:i|jos)\\b");

  private CatalogQueryParser() {}

  public static Optional<String> priceKeywordAfterCartNegation(String message) {
    Matcher match = PRICE_AFTER_CART_NEGATION.matcher(message == null ? "" : message);
    if (!match.matches()) {
      return Optional.empty();
    }
    String keyword = match.group(1).strip();
    if (keyword.isEmpty() || containsAny(TextNormalizer.normalize(keyword), CART_OR_ORDER_WORDS)) {
      return Optional.empty();
    }
    return Optional.of(keyword);
  }

  public static Optional<CatalogQuery> parse(String message) {
    var priceKeyword = priceKeywordAfterCartNegation(message);
    if (priceKeyword.isPresent()) {
      return Optional.of(
          new CatalogQuery(priceKeyword.get(), null, null, null, false, false, false, null, null));
    }

    String text = TextNormalizer.normalize(message);

    if (containsAny(text, CART_OR_ORDER_WORDS) || !isCatalogQuestion(text)) {
      return Optional.empty();
    }

    boolean cheapest = text.contains("najjeftin");
    boolean mostExpensive = text.contains("najskuplj");
    boolean descending =
        mostExpensive
            || text.contains("desc")
            || text.contains("opadaju")
            || text.contains("silazno");

    String mainText = text;
    String mainCategory = null;
    List<String> reserved = List.of();
    Matcher reserve = RESERVE_CLAUSE.matcher(text);
    if (reserve.find()) {
      String mainPart = text.substring(0, reserve.start());
      String candidate = category(mainPart);
      List<String> wanted = new ArrayList<>(categoriesInOrder(text.substring(reserve.end())));
      wanted.remove(candidate);
      if (candidate != null && !wanted.isEmpty()) {
        mainText = mainPart;
        mainCategory = candidate;
        reserved = wanted;
      }
    }

    Map<String, BigDecimal> limits = new LinkedHashMap<>();
    String withoutLimits = text;
    for (CategoryPattern candidate : CATEGORIES) {
      for (Pattern limit : candidate.limits()) {
        Matcher match = limit.matcher(withoutLimits);
        if (match.find()) {
          BigDecimal amount = amount(match.group(1));
          if (amount != null) {
            limits.putIfAbsent(candidate.key(), amount);
            withoutLimits =
                withoutLimits.substring(0, match.start())
                    + " ".repeat(match.end() - match.start())
                    + withoutLimits.substring(match.end());
          }
        }
      }
    }

    List<String> mentioned = categoriesInOrder(text);
    if (reserved.isEmpty() && mentioned.size() > 1) {
      boolean asksForPurchase =
          cheapest || mostExpensive || text.contains("mogu kupiti") || text.contains("mogu uzeti");
      if (!asksForPurchase
          || text.contains(" ili ")
          || parsePrice(withoutLimits, MAX_PRICE_PREFIX) == null) {
        return Optional.empty();
      }
      mainCategory = mentioned.getFirst();
      reserved = mentioned.subList(1, mentioned.size());
      mainText = withoutLimits;
    } else if (!reserved.isEmpty()) {
      mainText = withoutLimits.substring(0, mainText.length());
    }
    Map<String, BigDecimal> reservedLimits = new LinkedHashMap<>();
    for (String key : reserved) {
      if (limits.containsKey(key)) {
        reservedLimits.put(key, limits.get(key));
      }
    }
    BigDecimal maxPrice = parsePrice(mainText, MAX_PRICE_PREFIX);

    return Optional.of(
        new CatalogQuery(
            null,
            mainCategory != null ? mainCategory : category(mainText),
            parsePrice(mainText.replace("manje od", "ispod"), MIN_PRICE_PREFIX),
            maxPrice == null ? parsePrice(text, MAX_PRICE_PREFIX) : maxPrice,
            cheapest,
            mostExpensive,
            descending,
            reserved,
            reservedLimits));
  }

  static List<String> categoriesInOrder(String normalizedText) {
    Map<Integer, String> byPosition = new TreeMap<>();
    for (CategoryPattern candidate : CATEGORIES) {
      Matcher match = candidate.pattern().matcher(normalizedText);
      if (match.find()) {
        byPosition.put(match.start(), candidate.key());
      }
    }
    return List.copyOf(byPosition.values());
  }

  public static String category(String normalizedText) {
    for (CategoryPattern candidate : CATEGORIES) {
      if (candidate.pattern().matcher(normalizedText).find()) {
        return candidate.key();
      }
    }
    return null;
  }

  private static boolean isCatalogQuestion(String text) {
    boolean catalogWords = containsAny(text, CATALOG_WORDS) || category(text) != null;
    boolean asking = containsAny(text, ASKING_WORDS);
    return (catalogWords && asking) || containsAny(text, STANDALONE_CATALOG_QUESTIONS);
  }

  private static boolean containsAny(String text, List<String> words) {
    for (String word : words) {
      if (text.contains(word)) {
        return true;
      }
    }
    return false;
  }

  static BigDecimal parsePrice(String text, String prefix) {
    Matcher match = Pattern.compile("\\b" + prefix + "\\s*([0-9][0-9., ]{0,14})").matcher(text);
    if (!match.find()) {
      return null;
    }
    return amount(match.group(1));
  }

  private static BigDecimal amount(String value) {
    String raw = value.trim().replace(" ", "").replaceAll("[.,]+$", "");
    if (raw.contains(",") && raw.contains(".")) {
      raw = raw.replace(".", "").replace(",", ".");
    } else if (raw.contains(",")) {
      raw = raw.replace(",", ".");
    } else if (raw.matches("\\d{1,3}(\\.\\d{3})+")) {
      raw = raw.replace(".", "");
    }

    try {
      return new BigDecimal(raw);
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private record CategoryPattern(String key, Pattern pattern, List<Pattern> limits) {
    CategoryPattern(String key, String alternatives) {
      this(
          key,
          Pattern.compile("\\b(" + alternatives + ")\\b"),
          List.of(
              Pattern.compile(
                  "\\bza\\s+(?:neke\\s+|nove\\s+)?(?:"
                      + alternatives
                      + ")\\b[^.?!,]{0,25}?\\b(?:budzet|do|max(?:imalno)?|najvise|limit|ispod)\\b"
                      + "\\s*(?:mi\\s+)?(?:je\\s+|od\\s+)?([0-9][0-9.,]*)"),
              Pattern.compile(
                  "\\b(?:"
                      + alternatives
                      + ")\\s+(?:do|ispod|max(?:imalno)?|najvise)\\s+([0-9][0-9.,]*)")));
    }
  }
}
