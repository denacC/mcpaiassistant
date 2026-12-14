package com.aishop.backend.service.ai.catalog;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class CatalogAnswerFormatter {

  private static final Locale BOSNIAN = Locale.forLanguageTag("bs-BA");

  public record CatalogProduct(String name, BigDecimal price) {}

  public record ReservedProduct(String category, String name, BigDecimal price) {}

  public record BudgetAnswer(
      String status,
      BigDecimal budget,
      BigDecimal maxForMain,
      List<CatalogProduct> mainOptions,
      List<ReservedProduct> reserved,
      List<String> unavailableCategories,
      BigDecimal total,
      BigDecimal remaining) {}

  private record Noun(String nominative, String accusative, String plural, Gender gender) {}

  private enum Gender {
    MASCULINE("i", "koji", "koji", "je", "staje"),
    FEMININE("a", "koju", "koja", "je", "staje"),
    PLURAL("e", "koje", "koje", "su", "staju");

    final String ending;
    final String relative;
    final String subject;
    final String verb;
    final String fits;

    Gender(String ending, String relative, String subject, String verb, String fits) {
      this.ending = ending;
      this.relative = relative;
      this.subject = subject;
      this.verb = verb;
      this.fits = fits;
    }
  }

  private static final Noun PRODUCT =
      new Noun("proizvod", "proizvod", "proizvodi", Gender.MASCULINE);

  private CatalogAnswerFormatter() {}

  public static String unknownCategory() {
    return "Trenutno nemamo traženu kategoriju u katalogu.";
  }

  public static String noResults(CatalogQuery query) {
    if (query.keyword() != null) {
      return "Trenutno nemamo dostupnih proizvoda koji odgovaraju traženom nazivu.";
    }
    if (query.minPrice() != null) {
      return "Trenutno nemamo dostupnih proizvoda u traženom cjenovnom rasponu.";
    }
    if (query.category() != null && query.maxPrice() != null) {
      return "Trenutno nemamo dostupnih proizvoda u traženoj kategoriji do "
          + money(query.maxPrice())
          + " KM.";
    }
    if (query.category() != null) {
      return "Trenutno nemamo dostupnih proizvoda u traženoj kategoriji.";
    }
    if (query.maxPrice() != null) {
      return "Trenutno nemamo dostupnih proizvoda do " + money(query.maxPrice()) + " KM.";
    }
    return "Trenutno nemamo dostupnih proizvoda u prodavnici.";
  }

  public static String singleExtreme(CatalogQuery query, CatalogProduct product) {
    return (query.cheapest() ? "Najpovoljniji" : "Najskuplji")
        + " "
        + productNoun(query.category())
        + " u našoj ponudi je "
        + product.name()
        + ", po cijeni od "
        + money(product.price())
        + " KM.";
  }

  public static String list(CatalogQuery query, List<CatalogProduct> products) {
    StringBuilder answer =
        new StringBuilder(
            products.size() == 1
                ? "Trenutno imamo sljedeći proizvod"
                : "Trenutno imamo sljedeće proizvode");

    if (query.minPrice() != null) {
      answer.append(" od ").append(money(query.minPrice())).append(" KM");
    }
    if (query.maxPrice() != null) {
      answer.append(" do ").append(money(query.maxPrice())).append(" KM");
    }
    answer.append(":\n");

    for (int i = 0; i < products.size(); i++) {
      CatalogProduct product = products.get(i);
      answer
          .append("\n")
          .append(i + 1)
          .append(". ")
          .append(product.name())
          .append(" — ")
          .append(money(product.price()))
          .append(" KM");
    }

    answer.append(
        products.size() == 1
            ? "\n\nŽelite li više informacija o ovom proizvodu?"
            : "\n\nŽelite li više informacija o nekom od ovih proizvoda?");
    return answer.toString();
  }

  public static String budgetPlan(CatalogQuery query, BudgetAnswer plan) {
    Noun main = noun(query.category());
    String reservedFor =
        joined(query.reservedCategories().stream().map(key -> noun(key).accusative()).toList());
    String budget = money(plan.budget()) + " KM";

    return switch (plan.status()) {
      case "RESERVED_UNAVAILABLE" ->
          "Trenutno nemamo dostupnih proizvoda u kategoriji "
              + joined(plan.unavailableCategories())
              + ", pa ne mogu izračunati koliko vam ostaje za "
              + main.accusative()
              + ".";
      case "BUDGET_TOO_LOW" ->
          "Budžet od "
              + budget
              + " nije dovoljan. Samo "
              + reservedSummary(plan.reserved(), false)
              + " ukupno koštaju "
              + money(plan.budget().subtract(plan.maxForMain()))
              + " KM, pa ne ostaje ništa za "
              + main.accusative()
              + ".";
      case "NO_MAIN_PRODUCT" ->
          "Kada odvojite novac za "
              + reservedFor
              + " ("
              + reservedSummary(plan.reserved(), true)
              + "), za "
              + main.accusative()
              + " vam ostaje "
              + money(plan.maxForMain())
              + " KM. Trenutno nemamo dostupan "
              + main.nominative()
              + " do tog iznosa.";
      default ->
          query.singleExtreme()
              ? singlePlan(query, plan, main, reservedFor)
              : listPlan(query, plan, main, reservedFor);
    };
  }

  private static String singlePlan(
      CatalogQuery query, BudgetAnswer plan, Noun main, String reservedFor) {
    CatalogProduct chosen = plan.mainOptions().getFirst();
    String superlative = (query.cheapest() ? "najpovoljnij" : "najskuplj") + main.gender().ending;
    return "S budžetom od "
        + money(plan.budget())
        + " KM "
        + superlative
        + " "
        + main.nominative()
        + " "
        + main.gender().relative
        + " možete kupiti, a da vam ostane za "
        + reservedFor
        + ", "
        + main.gender().verb
        + " "
        + chosen.name()
        + " po cijeni od "
        + money(chosen.price())
        + " KM.\n\n"
        + (query.cheapest()
            ? reservedSentence(plan.reserved())
            : bestReservedSentence(query, plan.reserved()))
        + "\n\nUkupno: "
        + money(plan.total())
        + " KM, a ostaje vam "
        + money(plan.remaining())
        + " KM.";
  }

  private static String listPlan(
      CatalogQuery query, BudgetAnswer plan, Noun main, String reservedFor) {
    StringBuilder answer =
        new StringBuilder("Da vam od budžeta od ")
            .append(money(plan.budget()))
            .append(" KM ostane za ")
            .append(reservedFor)
            .append(", za ")
            .append(main.accusative())
            .append(" možete potrošiti do ")
            .append(money(plan.maxForMain()))
            .append(" KM.\n\n")
            .append(reservedSentence(plan.reserved()))
            .append("\n\n")
            .append(capitalize(main.plural()))
            .append(" do tog iznosa, ")
            .append(query.cheapest() ? "od najpovoljnijeg" : "od najskupljeg")
            .append(":\n");
    for (int i = 0; i < plan.mainOptions().size(); i++) {
      CatalogProduct product = plan.mainOptions().get(i);
      answer
          .append("\n")
          .append(i + 1)
          .append(". ")
          .append(product.name())
          .append(" — ")
          .append(money(product.price()))
          .append(" KM");
    }
    return answer.toString();
  }

  private static String reservedSentence(List<ReservedProduct> reserved) {
    List<String> parts = new ArrayList<>();
    for (ReservedProduct product : reserved) {
      Noun noun = noun(product.category());
      parts.add(
          "najpovoljnij"
              + noun.gender().ending
              + " "
              + noun.nominative()
              + " "
              + noun.gender().verb
              + " "
              + product.name()
              + " ("
              + money(product.price())
              + " KM)");
    }
    return capitalize(joined(parts)) + ".";
  }

  private static String bestReservedSentence(CatalogQuery query, List<ReservedProduct> reserved) {
    List<String> parts = new ArrayList<>();
    for (ReservedProduct product : reserved) {
      Noun noun = noun(product.category());
      BigDecimal limit = query.reservedLimits().get(product.category());
      parts.add(
          "najbolj"
              + noun.gender().ending
              + " "
              + noun.nominative()
              + (limit == null ? "" : " do " + money(limit) + " KM")
              + " "
              + noun.gender().subject
              + " vam "
              + noun.gender().fits
              + " u ostatak budžeta "
              + noun.gender().verb
              + " "
              + product.name()
              + " ("
              + money(product.price())
              + " KM)");
    }
    return capitalize(joined(parts)) + ".";
  }

  private static String reservedSummary(List<ReservedProduct> reserved, boolean withPrices) {
    List<String> parts = new ArrayList<>();
    for (ReservedProduct product : reserved) {
      parts.add(
          withPrices
              ? product.name() + ", " + money(product.price()) + " KM"
              : "najpovoljnij"
                  + noun(product.category()).gender().ending
                  + " "
                  + noun(product.category()).nominative());
    }
    return withPrices ? String.join("; ", parts) : joined(parts);
  }

  private static Noun noun(String category) {
    if (category == null) {
      return PRODUCT;
    }
    return switch (category) {
      case "laptop" -> new Noun("laptop", "laptop", "laptopi", Gender.MASCULINE);
      case "telefon" -> new Noun("telefon", "telefon", "telefoni", Gender.MASCULINE);
      case "mis" -> new Noun("miš", "miša", "miševi", Gender.MASCULINE);
      case "tastatur" -> new Noun("tastatura", "tastaturu", "tastature", Gender.FEMININE);
      case "slusalic" -> new Noun("slušalice", "slušalice", "slušalice", Gender.PLURAL);
      default -> PRODUCT;
    };
  }

  private static String joined(List<String> parts) {
    if (parts.size() <= 1) {
      return String.join("", parts);
    }
    return String.join(", ", parts.subList(0, parts.size() - 1)) + " i " + parts.getLast();
  }

  private static String capitalize(String text) {
    return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
  }

  public static String money(BigDecimal amount) {
    NumberFormat format = NumberFormat.getNumberInstance(BOSNIAN);
    format.setMinimumFractionDigits(2);
    format.setMaximumFractionDigits(2);
    return format.format(amount);
  }

  private static String productNoun(String category) {
    if (category == null) {
      return "dostupni proizvod";
    }
    return switch (category) {
      case "mis" -> "miš";
      case "laptop" -> "laptop";
      case "telefon" -> "telefon";
      default -> "dostupni proizvod";
    };
  }
}
