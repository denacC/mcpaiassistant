package com.aishop.backend.service;

import com.aishop.backend.dto.*;
import com.aishop.backend.exception.ConflictException;
import com.aishop.backend.exception.NotFoundException;
import java.util.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

@Slf4j
@Service
public class AiConversationService {
  static final int STALE_CLAIM_SECONDS = 120;
  static final String IN_PROGRESS =
      "Ova poruka se već obrađuje. Sačekajte odgovor prije ponovnog slanja.";

  private final JdbcTemplate db;
  private final AiChatService chat;
  private final PendingCartActionService pending;
  private final ObjectMapper mapper;
  private final TransactionTemplate transaction;

  public AiConversationService(
      JdbcTemplate db,
      AiChatService chat,
      PendingCartActionService pending,
      ObjectMapper mapper,
      PlatformTransactionManager transactionManager) {
    this.db = db;
    this.chat = chat;
    this.pending = pending;
    this.mapper = mapper;
    this.transaction = new TransactionTemplate(transactionManager);
  }

  public record Conversation(long id, String title, String createdAt, String updatedAt) {}

  public record ChatMessage(
      long id,
      String role,
      String content,
      String createdAt,
      List<AiChatResponse.PendingActionResponse> pendingActions) {}

  public record Detail(Conversation conversation, List<ChatMessage> messages) {}

  private final org.springframework.jdbc.core.RowMapper<Conversation> row =
      (rs, n) ->
          new Conversation(
              rs.getLong("id"),
              rs.getString("title"),
              rs.getTimestamp("created_at").toLocalDateTime().toString() + "Z",
              rs.getTimestamp("updated_at").toLocalDateTime().toString() + "Z");

  public List<Conversation> list(long user) {
    return db.query(
        "SELECT * FROM dbo.ai_conversations WHERE user_id=? ORDER BY updated_at DESC, id DESC",
        row,
        user);
  }

  public Conversation create(long user) {
    Long id =
        db.queryForObject(
            "INSERT INTO dbo.ai_conversations(user_id) OUTPUT INSERTED.id VALUES (?)",
            Long.class,
            user);
    return owned(user, id, false);
  }

  private Conversation owned(long user, long id, boolean lock) {
    var rows =
        db.query(
            "SELECT * FROM dbo.ai_conversations"
                + (lock ? " WITH (UPDLOCK, HOLDLOCK)" : "")
                + " WHERE id=? AND user_id=?",
            row,
            id,
            user);
    if (rows.isEmpty()) throw new NotFoundException("Conversation not found.");
    return rows.getFirst();
  }

  public Detail get(long user, long id) {
    var conversation = owned(user, id, false);
    var messages =
        db.query(
            "SELECT * FROM dbo.ai_messages WHERE conversation_id=? ORDER BY id",
            (rs, n) -> {
              String json = rs.getString("response_json");
              var actions =
                  json == null
                      ? List.<AiChatResponse.PendingActionResponse>of()
                      : activeActions(user, decode(json));
              return new ChatMessage(
                  rs.getLong("id"),
                  rs.getString("role"),
                  rs.getString("content"),
                  rs.getTimestamp("created_at").toLocalDateTime().toString() + "Z",
                  actions);
            },
            id);
    return new Detail(conversation, messages);
  }

  private List<AiChatResponse.PendingActionResponse> activeActions(
      long user, AiChatResponse response) {
    return response.pendingActions() == null
        ? List.of()
        : response.pendingActions().stream()
            .filter(a -> pending.isPending(user, a.actionId()))
            .toList();
  }

  private AiChatResponse decode(String json) {
    return mapper.readValue(json, AiChatResponse.class);
  }

  @Transactional
  public void delete(long user, long id) {
    owned(user, id, true);
    var responses =
        db.queryForList(
            "SELECT response_json FROM dbo.ai_messages WHERE conversation_id=? AND response_json IS NOT NULL",
            String.class,
            id);
    for (String json : responses)
      for (var action : decode(json).pendingActions()) pending.revoke(user, action.actionId());
    db.update("DELETE FROM dbo.ai_conversations WHERE id=? AND user_id=?", id, user);
  }

  public AiChatResponse send(
      long user, long id, String token, AiChatRequest request, UUID requestKey) {
    String key = requestKey.toString();
    AiChatResponse cached =
        transaction.execute(status -> {
          owned(user, id, false);
          return savedResponse(id, key);
        });
    if (cached != null) return cached;

    AiChatResponse winner = claim(id, key);
    if (winner != null) return winner;

    AiChatResponse response;
    try {
      var history =
          db.query(
              "SELECT TOP (24) role, content FROM dbo.ai_messages WHERE conversation_id=? ORDER BY id DESC",
              (rs, n) -> new AiChatRequest.ChatTurn(rs.getString(1), rs.getString(2)),
              id);
      Collections.reverse(history);
      response =
          request.cartAction() == null
              ? chat.chat(request.message(), token, user, history)
              : chat.prepareCartAction(user, request.cartAction());
    } catch (RuntimeException ex) {
      release(id, key);
      throw ex;
    }

    try {
      transaction.executeWithoutResult(status -> {
        owned(user, id, true);
        db.update(
            "INSERT INTO dbo.ai_messages(conversation_id,role,content) VALUES (?,'user',?)",
            id,
            request.message());
        db.update(
            "INSERT INTO dbo.ai_messages(conversation_id,role,content,response_json,request_key) VALUES (?,'assistant',?,?,?)",
            id,
            response.reply(),
            mapper.writeValueAsString(response),
            key);
        db.update(
            "UPDATE dbo.ai_conversations SET title=CASE WHEN title=N'Novi razgovor' THEN ? ELSE title END, updated_at=SYSUTCDATETIME() WHERE id=?",
            title(request.message()),
            id);
        db.update(
            "DELETE FROM dbo.ai_chat_requests WHERE conversation_id=? AND request_key=?", id, key);
      });
      return response;
    } catch (RuntimeException ex) {
      if (response.pendingActions() != null)
        for (var action : response.pendingActions()) pending.revoke(user, action.actionId());
      release(id, key);
      if (ex instanceof DuplicateKeyException) {
        AiChatResponse saved = savedResponse(id, key);
        if (saved != null) return saved;
      }
      throw ex;
    }
  }

  private AiChatResponse savedResponse(long id, String key) {
    var saved =
        db.queryForList(
            "SELECT response_json FROM dbo.ai_messages WHERE conversation_id=? AND request_key=?",
            String.class,
            id,
            key);
    return saved.isEmpty() ? null : decode(saved.getFirst());
  }

  private AiChatResponse claim(long id, String key) {
    try {
      db.update(
          "INSERT INTO dbo.ai_chat_requests(conversation_id,request_key) VALUES (?,?)", id, key);
      return null;
    } catch (DuplicateKeyException duplicate) {
      AiChatResponse finished = savedResponse(id, key);
      if (finished != null) return finished;
      int takenOver =
          db.update(
              "UPDATE dbo.ai_chat_requests SET started_at=SYSUTCDATETIME() WHERE conversation_id=? AND request_key=? AND started_at < DATEADD(SECOND, ?, SYSUTCDATETIME())",
              id,
              key,
              -STALE_CLAIM_SECONDS);
      if (takenOver == 1) {
        log.warn("Taking over stale chat request: conversationId={}, requestKey={}", id, key);
        return null;
      }
      throw new ConflictException(IN_PROGRESS);
    }
  }

  private void release(long id, String key) {
    try {
      db.update(
          "DELETE FROM dbo.ai_chat_requests WHERE conversation_id=? AND request_key=?", id, key);
    } catch (RuntimeException ex) {
      log.warn("Could not release chat request: conversationId={}, requestKey={}", id, key, ex);
    }
  }

  static String title(String text) {
    String title = text.strip().replaceAll("\\s+", " ");
    return title.length() > 80 ? title.substring(0, 77) + "…" : title;
  }
}
