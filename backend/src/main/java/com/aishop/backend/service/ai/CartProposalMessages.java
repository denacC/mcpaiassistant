package com.aishop.backend.service.ai;

import com.aishop.backend.dto.AiChatResponse.PendingActionResponse;
import com.aishop.backend.service.PendingCartActionService.PendingAction;
import java.util.List;

public final class CartProposalMessages {

  static final String PENDING_STATUS = "PENDING_CONFIRMATION";
  private static final String NOT_CHANGED_YET = "Korpa jos nije promijenjena. ";

  private CartProposalMessages() {}

  public static PendingActionResponse toResponse(PendingAction action) {
    return new PendingActionResponse(
        action.actionId(),
        action.type().name(),
        action.productId(),
        action.itemId(),
        action.quantity(),
        action.expiresAt().toString(),
        PENDING_STATUS);
  }

  public static String forProposals(List<PendingActionResponse> proposals) {
    StringBuilder confirmation = new StringBuilder();
    for (PendingActionResponse proposal : proposals) {
      confirmation.append(describe(proposal.type(), proposal.quantity())).append(' ');
    }
    return confirmation.append(NOT_CHANGED_YET).append("Potrebna je potvrda radnje.").toString();
  }

  public static String forAction(PendingAction action) {
    return describe(action.type().name(), action.quantity())
        + " "
        + NOT_CHANGED_YET
        + "Potrebna je potvrda.";
  }

  private static String describe(String type, Integer quantity) {
    return switch (type) {
      case "ADD" ->
          String.format(
              "Pripremljeno je dodavanje %d komada odabranog proizvoda u korpu.", quantity);
      case "REMOVE" -> "Pripremljeno je uklanjanje odabrane stavke iz korpe.";
      case "UPDATE" ->
          String.format(
              "Pripremljena je promjena količine odabrane stavke na %d komada.", quantity);
      default -> "Pripremljena je promjena korpe.";
    };
  }
}
