CREATE TABLE dbo.ai_cart_proposals (
    action_id VARCHAR(36) NOT NULL CONSTRAINT pk_ai_cart_proposals PRIMARY KEY,
    user_id BIGINT NOT NULL CONSTRAINT fk_ai_cart_proposals_user REFERENCES dbo.users(id),
    request_id VARCHAR(64) NULL,
    type VARCHAR(10) NOT NULL CONSTRAINT ck_ai_cart_proposals_type CHECK (type IN ('ADD','REMOVE','UPDATE')),
    product_id BIGINT NULL,
    item_id BIGINT NULL,
    quantity INT NULL,
    status VARCHAR(12) NOT NULL CONSTRAINT ck_ai_cart_proposals_status CHECK (status IN ('PENDING','CONFIRMED','FAILED','REVOKED','EXPIRED')),
    expires_at DATETIME2 NOT NULL,
    created_at DATETIME2 NOT NULL,
    decided_at DATETIME2 NULL,
    outcome NVARCHAR(500) NULL
);

CREATE INDEX ix_ai_cart_proposals_request ON dbo.ai_cart_proposals(user_id, request_id, status);

CREATE TABLE dbo.ai_chat_requests (
    conversation_id BIGINT NOT NULL CONSTRAINT fk_ai_chat_requests_conversation REFERENCES dbo.ai_conversations(id) ON DELETE CASCADE,
    request_key VARCHAR(36) NOT NULL,
    started_at DATETIME2 NOT NULL CONSTRAINT df_ai_chat_requests_started_at DEFAULT SYSUTCDATETIME(),
    CONSTRAINT pk_ai_chat_requests PRIMARY KEY (conversation_id, request_key)
);
