-- SpendWise: початкова схема. Сумісна з PostgreSQL та H2 (MODE=PostgreSQL).
-- Гроші зберігаються як NUMERIC(14,2) — без похибок чисел з рухомою комою.

CREATE TABLE users (
    id                  UUID PRIMARY KEY,
    email               VARCHAR(254) NOT NULL,
    password_hash       VARCHAR(255) NOT NULL,
    display_name        VARCHAR(100) NOT NULL,
    preferred_currency  VARCHAR(3)   NOT NULL DEFAULT 'UAH',
    role                VARCHAR(20)  NOT NULL DEFAULT 'USER',
    status              VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    email_verified      BOOLEAN      NOT NULL DEFAULT FALSE,
    ml_consent          BOOLEAN      NOT NULL DEFAULT FALSE,
    monthly_budget      NUMERIC(14,2),
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    version             BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_users_email UNIQUE (email)
);

CREATE TABLE email_tokens (
    id          UUID PRIMARY KEY,
    user_id     UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    purpose     VARCHAR(30) NOT NULL,
    token_hash  VARCHAR(64) NOT NULL,
    expires_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    used_at     TIMESTAMP WITH TIME ZONE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_email_tokens_hash UNIQUE (token_hash)
);

CREATE TABLE refresh_tokens (
    id           UUID PRIMARY KEY,
    user_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    family_id    UUID NOT NULL,
    token_hash   VARCHAR(64) NOT NULL,
    expires_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    revoked_at   TIMESTAMP WITH TIME ZONE,
    replaced_by  UUID,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_refresh_tokens_hash UNIQUE (token_hash)
);
CREATE INDEX ix_refresh_tokens_family ON refresh_tokens(family_id);

CREATE TABLE outbox_emails (
    id          UUID PRIMARY KEY,
    to_address  VARCHAR(254) NOT NULL,
    subject     VARCHAR(255) NOT NULL,
    body        VARCHAR(20000) NOT NULL,
    action_url  VARCHAR(1000),
    action_label VARCHAR(100),
    delivered   BOOLEAN NOT NULL DEFAULT FALSE,
    created_at  TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX ix_outbox_emails_created ON outbox_emails(created_at);

CREATE TABLE categories (
    id               UUID PRIMARY KEY,
    owner_id         UUID REFERENCES users(id) ON DELETE CASCADE,
    name             VARCHAR(80) NOT NULL,
    name_normalized  VARCHAR(80) NOT NULL,
    color            VARCHAR(7)  NOT NULL,
    icon             VARCHAR(40) NOT NULL DEFAULT 'tag',
    system_key       VARCHAR(40),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    version          BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_categories_owner_name UNIQUE (owner_id, name_normalized),
    CONSTRAINT uq_categories_system_key UNIQUE (system_key)
);

CREATE TABLE category_budgets (
    id           UUID PRIMARY KEY,
    user_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    category_id  UUID NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
    amount       NUMERIC(14,2) NOT NULL,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_category_budgets UNIQUE (user_id, category_id)
);

CREATE TABLE expense_groups (
    id             UUID PRIMARY KEY,
    name           VARCHAR(100) NOT NULL,
    description    VARCHAR(500),
    kind           VARCHAR(20)  NOT NULL DEFAULT 'TRIP',
    base_currency  VARCHAR(3)   NOT NULL,
    status         VARCHAR(20)  NOT NULL DEFAULT 'ACTIVE',
    created_by     UUID NOT NULL REFERENCES users(id),
    created_at     TIMESTAMP WITH TIME ZONE NOT NULL,
    closed_at      TIMESTAMP WITH TIME ZONE,
    closed_by      UUID REFERENCES users(id),
    version        BIGINT NOT NULL DEFAULT 0
);

CREATE TABLE group_members (
    id         UUID PRIMARY KEY,
    group_id   UUID NOT NULL REFERENCES expense_groups(id) ON DELETE CASCADE,
    user_id    UUID NOT NULL REFERENCES users(id),
    role       VARCHAR(20) NOT NULL,
    status     VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    joined_at  TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_group_members UNIQUE (group_id, user_id)
);
CREATE INDEX ix_group_members_user ON group_members(user_id);

CREATE TABLE group_invitations (
    id               UUID PRIMARY KEY,
    group_id         UUID NOT NULL REFERENCES expense_groups(id) ON DELETE CASCADE,
    email            VARCHAR(254) NOT NULL,
    invited_user_id  UUID REFERENCES users(id),
    invited_by       UUID NOT NULL REFERENCES users(id),
    token_hash       VARCHAR(64) NOT NULL,
    status           VARCHAR(20) NOT NULL,
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    responded_at     TIMESTAMP WITH TIME ZONE,
    CONSTRAINT uq_group_invitations_token UNIQUE (token_hash)
);
CREATE INDEX ix_group_invitations_email ON group_invitations(email);

CREATE TABLE expenses (
    id            UUID PRIMARY KEY,
    owner_id      UUID NOT NULL REFERENCES users(id),
    payer_id      UUID NOT NULL REFERENCES users(id),
    group_id      UUID REFERENCES expense_groups(id) ON DELETE CASCADE,
    amount        NUMERIC(14,2) NOT NULL,
    currency      VARCHAR(3) NOT NULL,
    description   VARCHAR(500) NOT NULL,
    expense_date  DATE NOT NULL,
    category_id   UUID REFERENCES categories(id) ON DELETE SET NULL,
    split_type    VARCHAR(20),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    version       BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_expenses_amount_positive CHECK (amount > 0)
);
CREATE INDEX ix_expenses_owner_date ON expenses(owner_id, expense_date);
CREATE INDEX ix_expenses_group_date ON expenses(group_id, expense_date);

CREATE TABLE expense_shares (
    id          UUID PRIMARY KEY,
    expense_id  UUID NOT NULL REFERENCES expenses(id) ON DELETE CASCADE,
    user_id     UUID NOT NULL REFERENCES users(id),
    amount      NUMERIC(14,2) NOT NULL,
    percent     NUMERIC(7,4),
    weight      INT,
    CONSTRAINT uq_expense_shares UNIQUE (expense_id, user_id)
);
CREATE INDEX ix_expense_shares_user ON expense_shares(user_id);

CREATE TABLE settlements (
    id            UUID PRIMARY KEY,
    group_id      UUID NOT NULL REFERENCES expense_groups(id) ON DELETE CASCADE,
    debtor_id     UUID NOT NULL REFERENCES users(id),
    creditor_id   UUID NOT NULL REFERENCES users(id),
    amount        NUMERIC(14,2) NOT NULL,
    currency      VARCHAR(3) NOT NULL,
    status        VARCHAR(20) NOT NULL,
    note          VARCHAR(300),
    created_by    UUID NOT NULL REFERENCES users(id),
    created_at    TIMESTAMP WITH TIME ZONE NOT NULL,
    resolved_at   TIMESTAMP WITH TIME ZONE,
    resolved_by   UUID REFERENCES users(id),
    version       BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT ck_settlements_amount_positive CHECK (amount > 0)
);
CREATE INDEX ix_settlements_group ON settlements(group_id);

CREATE TABLE group_audit_log (
    id           UUID PRIMARY KEY,
    group_id     UUID NOT NULL REFERENCES expense_groups(id) ON DELETE CASCADE,
    actor_id     UUID REFERENCES users(id),
    action       VARCHAR(40) NOT NULL,
    entity_type  VARCHAR(30),
    entity_id    UUID,
    summary      VARCHAR(500) NOT NULL,
    details      VARCHAR(10000),
    dedup_key    VARCHAR(120),
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_group_audit_dedup UNIQUE (dedup_key)
);
CREATE INDEX ix_group_audit_group ON group_audit_log(group_id, created_at);

CREATE TABLE ml_predictions (
    id                     UUID PRIMARY KEY,
    expense_id             UUID NOT NULL REFERENCES expenses(id) ON DELETE CASCADE,
    suggested_category_id  UUID REFERENCES categories(id) ON DELETE SET NULL,
    confidence             DOUBLE PRECISION NOT NULL,
    model_version          VARCHAR(40) NOT NULL,
    source_version         BIGINT NOT NULL,
    accepted               BOOLEAN,
    created_at             TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_ml_predictions_expense UNIQUE (expense_id)
);

CREATE TABLE classification_jobs (
    id                  UUID PRIMARY KEY,
    expense_id          UUID NOT NULL REFERENCES expenses(id) ON DELETE CASCADE,
    owner_id            UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    source_version      BIGINT NOT NULL,
    model_version       VARCHAR(40) NOT NULL,
    status              VARCHAR(20) NOT NULL,
    attempts            INT NOT NULL DEFAULT 0,
    available_at        TIMESTAMP WITH TIME ZONE NOT NULL,
    lease_until         TIMESTAMP WITH TIME ZONE,
    lease_token         UUID,
    last_error          VARCHAR(500),
    result_category_id  UUID REFERENCES categories(id) ON DELETE SET NULL,
    result_confidence   DOUBLE PRECISION,
    applied             BOOLEAN NOT NULL DEFAULT FALSE,
    created_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at          TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_classification_jobs UNIQUE (expense_id, source_version, model_version)
);
CREATE INDEX ix_classification_jobs_status ON classification_jobs(status, available_at);

CREATE TABLE idempotency_keys (
    id               UUID PRIMARY KEY,
    user_id          UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    operation        VARCHAR(100) NOT NULL,
    idem_key         VARCHAR(100) NOT NULL,
    request_hash     VARCHAR(64) NOT NULL,
    response_status  INT,
    response_body    VARCHAR(20000),
    created_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at       TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uq_idempotency_keys UNIQUE (user_id, operation, idem_key)
);

CREATE TABLE ml_feedback (
    id           UUID PRIMARY KEY,
    user_id      UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    description  VARCHAR(500) NOT NULL,
    category_id  UUID NOT NULL REFERENCES categories(id) ON DELETE CASCADE,
    created_at   TIMESTAMP WITH TIME ZONE NOT NULL
);
