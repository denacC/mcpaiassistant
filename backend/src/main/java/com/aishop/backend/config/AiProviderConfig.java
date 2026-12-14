package com.aishop.backend.config;

import java.util.Arrays;
import java.util.Locale;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

@Slf4j
@Configuration(proxyBeanMethods = false)
public class AiProviderConfig {

  static final String PROVIDER_PROPERTY = "spring.ai.model.chat";

  public enum AiProvider {
    OLLAMA,
    OPENAI;

    static AiProvider from(String value) {
      String normalized = value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
      return Arrays.stream(values())
          .filter(provider -> provider.name().equals(normalized))
          .findFirst()
          .orElseThrow(() ->
              new IllegalStateException(
                  "Unsupported AI provider '"
                      + value
                      + "'. Set AI_PROVIDER to one of: ollama, openai."));
    }
  }

  private final AiProvider provider;

  public AiProviderConfig(Environment environment) {
    this.provider = AiProvider.from(environment.getProperty(PROVIDER_PROPERTY, "ollama"));

    switch (provider) {
      case OLLAMA -> {
        requireProperty(environment, "spring.ai.ollama.chat.model", "OLLAMA_MODEL");
        log.info(
            "AI provider: Ollama (baseUrl={}, model={})",
            environment.getProperty("spring.ai.ollama.base-url"),
            environment.getProperty("spring.ai.ollama.chat.model"));
      }
      case OPENAI -> {
        requireProperty(environment, "spring.ai.openai.api-key", "OPENAI_API_KEY");
        log.info(
            "AI provider: OpenAI-compatible API (baseUrl={}, model={})",
            environment.getProperty("spring.ai.openai.base-url"),
            environment.getProperty("spring.ai.openai.chat.model"));
      }
    }
  }

  public AiProvider provider() {
    return provider;
  }

  private void requireProperty(Environment environment, String property, String variable) {
    String value = environment.getProperty(property);
    if (value == null || value.isBlank()) {
      throw new IllegalStateException(
          "AI provider '"
              + provider.name().toLowerCase(Locale.ROOT)
              + "' requires the "
              + variable
              + " environment variable.");
    }
  }
}
