package com.aishop.backend.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.aishop.backend.config.AiProviderConfig.AiProvider;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class AiProviderConfigTests {

  @Test
  void defaultsToOllamaWhenNoProviderIsSet() {
    MockEnvironment env = new MockEnvironment().withProperty("spring.ai.ollama.chat.model", "m");

    assertEquals(AiProvider.OLLAMA, new AiProviderConfig(env).provider());
  }

  @Test
  void selectsOpenAiWhenApiKeyIsPresent() {
    MockEnvironment env =
        new MockEnvironment()
            .withProperty(AiProviderConfig.PROVIDER_PROPERTY, "OpenAI")
            .withProperty("spring.ai.openai.api-key", "sk-test");

    assertEquals(AiProvider.OPENAI, new AiProviderConfig(env).provider());
  }

  @Test
  void rejectsUnsupportedProvider() {
    MockEnvironment env =
        new MockEnvironment().withProperty(AiProviderConfig.PROVIDER_PROPERTY, "gemini");

    IllegalStateException error =
        assertThrows(IllegalStateException.class, () -> new AiProviderConfig(env));
    assertTrue(error.getMessage().contains("Unsupported AI provider 'gemini'"), error.getMessage());
    assertTrue(error.getMessage().contains("AI_PROVIDER"), error.getMessage());
  }

  @Test
  void rejectsBlankProvider() {
    MockEnvironment env =
        new MockEnvironment().withProperty(AiProviderConfig.PROVIDER_PROPERTY, " ");

    assertThrows(IllegalStateException.class, () -> new AiProviderConfig(env));
  }

  @Test
  void openAiRequiresApiKey() {
    MockEnvironment env =
        new MockEnvironment()
            .withProperty(AiProviderConfig.PROVIDER_PROPERTY, "openai")
            .withProperty("spring.ai.openai.api-key", "");

    IllegalStateException error =
        assertThrows(IllegalStateException.class, () -> new AiProviderConfig(env));
    assertTrue(error.getMessage().contains("OPENAI_API_KEY"), error.getMessage());
  }

  @Test
  void ollamaRequiresModel() {

    MockEnvironment env =
        new MockEnvironment()
            .withProperty(AiProviderConfig.PROVIDER_PROPERTY, "ollama")
            .withProperty("spring.ai.ollama.chat.model", "");

    IllegalStateException error =
        assertThrows(IllegalStateException.class, () -> new AiProviderConfig(env));
    assertTrue(error.getMessage().contains("OLLAMA_MODEL"), error.getMessage());
  }

  @Test
  void ollamaWithoutAnyModelPropertyFailsToo() {
    assertThrows(IllegalStateException.class, () -> new AiProviderConfig(new MockEnvironment()));
  }
}
