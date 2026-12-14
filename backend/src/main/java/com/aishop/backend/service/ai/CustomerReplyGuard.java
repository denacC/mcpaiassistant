package com.aishop.backend.service.ai;

import com.aishop.backend.service.AiToolPolicy;
import com.aishop.backend.service.CartAddMcpService;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class CustomerReplyGuard {

  static final String UNCLEAR_ANSWER =
      "Nisam uspio pripremiti jasan odgovor. Molim vas pokušajte ponovo.";

  private static final Pattern TOOL_NAMES =
      Pattern.compile(
          "(?s).*\\b(?:searchProducts|getProductDetails|getCategories|getMyCart|getMyOrders|addToCart|removeFromCart|updateCartQuantity|planPurchaseWithinBudget)\\b.*");
  private static final Pattern MARKDOWN_EMPHASIS = Pattern.compile("\\*\\*|__");
  private static final Pattern MARKDOWN_HEADING = Pattern.compile("(?m)^\\s{0,3}#{1,6}\\s+");
  private static final Pattern LABELLED_ID = Pattern.compile("(?i)\\s*\\(ID:\\s*\\d+\\)");
  private static final Pattern INTERNAL_ID_FIELD =
      Pattern.compile(
          "(?i)\\b(?:productId|categoryId|conversationId|product_id|category_id|conversation_id)\\s*[:=]\\s*\\d+");

  private static final List<String> CART_CONFIRMATION_CLAIMS =
      List.of(
          "pripremio sam dodavanje",
          "pripremio sam uklanjanje",
          "pripremljeno je dodavanje",
          "pripremljena je promjena",
          "spremno za potvrdu",
          "uspješno pripremljen",
          "uspešno pripremljen",
          "uspjesno pripremljen",
          "dodavanje je pripremljeno",
          "dodao sam",
          "dodano u korpu",
          "dodato u korpu",
          "potvrdite radnju",
          "kliknite na potvrdu",
          "kliknite na ovu poruku");

  private static final List<String> CART_ACTION_WORDS =
      List.of(
          "dodaj",
          "ubaci",
          "stavi u korpu",
          "ukloni",
          "izbaci",
          "promijeni koli",
          "povecaj koli",
          "povećaj koli",
          "smanji koli");

  private CustomerReplyGuard() {}

  public static String sanitize(String response) {
    if (response == null) {
      return "";
    }
    String text = response.trim();
    if (text.startsWith("{")
        || text.startsWith("[")
        || text.startsWith("```")
        || TOOL_NAMES.matcher(text).matches()
        || text.contains("MCP")
        || text.contains("{\"")) {
      return UNCLEAR_ANSWER;
    }
    String plain =
        MARKDOWN_HEADING.matcher(MARKDOWN_EMPHASIS.matcher(text).replaceAll("")).replaceAll("");
    String withoutLabels = LABELLED_ID.matcher(plain).replaceAll("");
    return INTERNAL_ID_FIELD.matcher(withoutLabels).replaceAll("").trim();
  }

  public static String withoutProposal(AiToolPolicy.Intent intent, String message, String reply) {

    if (intent == AiToolPolicy.Intent.CART_ADD
        && reply.startsWith(CartAddMcpService.PREPARED_PREFIX)) {
      return "Nisam uspio pripremiti prijedlog dodavanja. Korpa nije promijenjena.";
    }
    if (claimsCartConfirmation(reply)) {
      return "Nisam uspio pripremiti promjenu korpe, pa korpa nije promijenjena. "
          + "Molim te pokusaj ponovo.";
    }
    if (reply.isBlank()) {
      return isCartActionRequest(message)
          ? "Nisam uspio pripremiti trazenu promjenu korpe. Pokusaj ponovo."
          : "Nisam uspio obraditi pitanje. Pokusaj ga postaviti ponovo.";
    }
    return reply;
  }

  static boolean claimsCartConfirmation(String reply) {
    if (reply == null || reply.isBlank()) {
      return false;
    }
    String text = reply.toLowerCase(Locale.ROOT);
    return CART_CONFIRMATION_CLAIMS.stream().anyMatch(text::contains);
  }

  static boolean isCartActionRequest(String message) {
    String text = message == null ? "" : message.toLowerCase(Locale.ROOT);
    return CART_ACTION_WORDS.stream().anyMatch(text::contains);
  }
}
