package com.aishop.backend.service.ai.intent;

import com.aishop.backend.service.AiToolPolicy;
import java.util.Optional;

public interface AiIntentHandler {

  boolean supports(AiToolPolicy.Intent intent);

  Optional<String> handle(AiChatContext context);
}
