package com.aishop.backend.service;

import com.aishop.backend.service.ai.McpRecordReader;
import com.aishop.backend.service.ai.McpToolCallbacks;
import com.aishop.backend.service.ai.TextNormalizer;
import com.aishop.backend.service.ai.catalog.CatalogAnswerFormatter;
import com.aishop.backend.service.ai.catalog.CatalogAnswerFormatter.BudgetAnswer;
import com.aishop.backend.service.ai.catalog.CatalogAnswerFormatter.CatalogProduct;
import com.aishop.backend.service.ai.catalog.CatalogAnswerFormatter.ReservedProduct;
import com.aishop.backend.service.ai.catalog.CatalogQuery;
import com.aishop.backend.service.ai.catalog.CatalogQueryParser;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

@Slf4j
@Service
public class CatalogMcpAnswerService {

  private static final Pattern MASCULINE_GENITIVE_AFTER_VOWEL =
      Pattern.compile("(\\p{L}+[aeiouyAEIOUY])-?[jJ][aA]");
  private static final Pattern MASCULINE_GENITIVE = Pattern.compile("(\\p{L}{4,})-?[aA]");
  private static final Pattern FEMININE_GENITIVE = Pattern.compile("(\\p{L}{4,})[eE]");

  private final ObjectMapper mapper;
  private final McpRecordReader recordReader;

  public CatalogMcpAnswerService(ObjectMapper mapper) {
    this.mapper = mapper;
    this.recordReader = new McpRecordReader(mapper);
  }

  public String tryAnswer(String message, ToolCallback[] callbacks) {
    Optional<CatalogQuery> parsed = CatalogQueryParser.parse(message);
    if (parsed.isEmpty()) {
      return null;
    }
    CatalogQuery query = parsed.get();

    if (query.budgetPlan()) {
      return answerBudgetPlan(query, callbacks);
    }

    ToolCallback searchTool = requireTool(callbacks, "searchProducts");

    ObjectNode args = mapper.createObjectNode();
    if (query.keyword() != null) {
      args.put("keyword", query.keyword());
    }
    if (query.category() != null) {
      Optional<Long> categoryId = resolveCategoryId(query.category(), callbacks);
      if (categoryId.isEmpty()) {
        return CatalogAnswerFormatter.unknownCategory();
      }
      args.put("categoryId", categoryId.get());
    }

    if (query.maxPrice() != null) {
      args.put("maxPrice", query.maxPrice());
    }
    if (query.minPrice() != null) {
      args.put("minPrice", query.minPrice());
    }
    args.put("sortDirection", query.descending() ? "DESC" : "ASC");
    args.put("limit", query.limit());
    args.put("availableOnly", true);

    log.debug("Direct MCP catalog search: {}", args);

    List<CatalogProduct> products = List.of();
    for (String keyword :
        query.keyword() == null ? List.of("") : keywordVariants(query.keyword())) {
      if (!keyword.isEmpty()) {
        args.put("keyword", keyword);
      }
      products = search(searchTool, args);
      if (!products.isEmpty()) {
        break;
      }
    }

    log.debug("Direct MCP catalog search returned {} products", products.size());

    if (products.isEmpty()) {
      return CatalogAnswerFormatter.noResults(query);
    }
    if (query.singleExtreme()) {
      return CatalogAnswerFormatter.singleExtreme(query, products.getFirst());
    }
    return CatalogAnswerFormatter.list(query, products);
  }

  private String answerBudgetPlan(CatalogQuery query, ToolCallback[] callbacks) {
    ToolCallback planTool = requireTool(callbacks, "planPurchaseWithinBudget");
    Optional<Long> mainId = resolveCategoryId(query.category(), callbacks);
    if (mainId.isEmpty()) {
      return CatalogAnswerFormatter.unknownCategory();
    }
    ObjectNode args = mapper.createObjectNode();
    args.put("budget", query.maxPrice());
    args.put("mainCategoryId", mainId.get());
    var reserved = args.putArray("reserved");
    for (String category : query.reservedCategories()) {
      Optional<Long> id = resolveCategoryId(category, callbacks);
      if (id.isEmpty()) {
        return CatalogAnswerFormatter.unknownCategory();
      }
      ObjectNode item = reserved.addObject().put("categoryId", id.get());
      BigDecimal limit = query.reservedLimits().get(category);
      if (limit != null) {
        item.put("maxPrice", limit);
      }
    }
    String preference = query.cheapest() ? "CHEAPEST" : "MOST_EXPENSIVE";
    args.put("preference", preference);
    args.put("reservedPreference", preference);
    args.put("limit", query.singleExtreme() ? 1 : 5);

    log.debug("Direct MCP budget plan: {}", args);
    JsonNode plan = recordReader.readObject(planTool.call(args.toString()), "status");
    return CatalogAnswerFormatter.budgetPlan(query, budgetAnswer(plan));
  }

  private static BudgetAnswer budgetAnswer(JsonNode plan) {
    String status = plan.path("status").asText("");
    if (status.isBlank() || decimal(plan.path("budget")) == null) {
      throw new IllegalStateException("Incomplete budget plan in MCP response");
    }
    List<CatalogProduct> options = new ArrayList<>();
    for (JsonNode option : plan.path("mainOptions")) {
      options.add(new CatalogProduct(option.path("name").asText(), requiredPrice(option)));
    }
    List<ReservedProduct> reserved = new ArrayList<>();
    for (JsonNode product : plan.path("reserved")) {
      reserved.add(
          new ReservedProduct(
              CatalogQueryParser.category(
                  TextNormalizer.normalize(product.path("category").asText(""))),
              product.path("name").asText(),
              requiredPrice(product)));
    }
    List<String> unavailable = new ArrayList<>();
    plan.path("unavailableReservedCategories").forEach(name -> unavailable.add(name.asText()));
    if ("OK".equals(status) && (options.isEmpty() || decimal(plan.path("total")) == null)) {
      throw new IllegalStateException("Incomplete budget plan in MCP response");
    }
    return new BudgetAnswer(
        status,
        decimal(plan.path("budget")),
        decimal(plan.path("maxForMain")),
        options,
        reserved,
        unavailable,
        decimal(plan.path("total")),
        decimal(plan.path("remaining")));
  }

  private static BigDecimal requiredPrice(JsonNode product) {
    BigDecimal price = decimal(product.path("price"));
    if (price == null || price.signum() < 0 || product.path("name").asText("").isBlank()) {
      throw new IllegalStateException("Invalid product in MCP budget plan");
    }
    return price;
  }

  private static BigDecimal decimal(JsonNode node) {
    if (node.isMissingNode() || node.isNull()) {
      return null;
    }
    try {
      return new BigDecimal(node.asText());
    } catch (NumberFormatException ex) {
      throw new IllegalStateException("Invalid amount in MCP budget plan", ex);
    }
  }

  static List<String> keywordVariants(String keyword) {
    String[] words = keyword.strip().split("\\s+");
    String[] masculine = new String[words.length];
    String[] feminine = new String[words.length];
    for (int i = 0; i < words.length; i++) {
      masculine[i] = masculineBase(words[i]);
      Matcher match = FEMININE_GENITIVE.matcher(words[i]);
      feminine[i] = match.matches() ? match.group(1) + "a" : words[i];
    }
    return Stream.of(
            String.join(" ", words), String.join(" ", masculine), String.join(" ", feminine))
        .distinct()
        .toList();
  }

  private static String masculineBase(String word) {
    Matcher afterVowel = MASCULINE_GENITIVE_AFTER_VOWEL.matcher(word);
    if (afterVowel.matches()) {
      return afterVowel.group(1);
    }
    Matcher match = MASCULINE_GENITIVE.matcher(word);
    return match.matches() ? match.group(1) : word;
  }

  private List<CatalogProduct> search(ToolCallback tool, ObjectNode args) {
    return validated(recordReader.readRecords(tool.call(args.toString())));
  }

  private Optional<Long> resolveCategoryId(String category, ToolCallback[] callbacks) {
    ToolCallback categoriesTool = requireTool(callbacks, "getCategories");
    for (JsonNode candidate : recordReader.readRecords(categoriesTool.call("{}"))) {
      String name = TextNormalizer.normalize(candidate.path("name").asText(""));
      if (category.equals(CatalogQueryParser.category(name))) {
        long id = candidate.path("id").asLong();
        return id > 0 ? Optional.of(id) : Optional.empty();
      }
    }
    return Optional.empty();
  }

  private static List<CatalogProduct> validated(List<JsonNode> records) {
    List<CatalogProduct> products = new ArrayList<>(records.size());
    for (JsonNode record : records) {
      String name = record.path("name").asText("");
      long id = record.path("id").asLong();
      JsonNode priceNode = record.path("price");

      if (name.isBlank() || id <= 0 || priceNode.isMissingNode() || priceNode.isNull()) {
        throw new IllegalStateException("Incomplete product in MCP response");
      }

      BigDecimal price;
      try {
        price = new BigDecimal(priceNode.asText());
      } catch (NumberFormatException ex) {
        throw new IllegalStateException("Invalid price in MCP response", ex);
      }
      if (price.signum() < 0) {
        throw new IllegalStateException("Negative price in MCP response");
      }
      products.add(new CatalogProduct(name, price));
    }
    return products;
  }

  private static ToolCallback requireTool(ToolCallback[] callbacks, String name) {
    ToolCallback tool = McpToolCallbacks.find(callbacks, name);
    if (tool == null) {
      throw new IllegalStateException("MCP " + name + " tool is not available");
    }
    return tool;
  }
}
