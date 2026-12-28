CREATE TABLE fraud_case (
    id VARCHAR(40) PRIMARY KEY,
    title VARCHAR(180) NOT NULL,
    channel VARCHAR(12) NOT NULL,
    amount DECIMAL(18,2) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(20) NOT NULL,
    risk INTEGER NOT NULL,
    observed_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version INTEGER NOT NULL DEFAULT 0
);
CREATE TABLE evidence (
    id VARCHAR(40) PRIMARY KEY,
    case_id VARCHAR(40) NOT NULL REFERENCES fraud_case(id),
    description VARCHAR(1000) NOT NULL,
    source VARCHAR(100) NOT NULL
);
CREATE TABLE conversation (
    id VARCHAR(36) PRIMARY KEY,
    owner VARCHAR(80) NOT NULL,
    can_write BOOLEAN NOT NULL,
    transport VARCHAR(20) NOT NULL,
    current_case VARCHAR(40),
    turns INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE conversation_turn (
    id VARCHAR(36) PRIMARY KEY,
    conversation_id VARCHAR(36) NOT NULL REFERENCES conversation(id) ON DELETE CASCADE,
    role VARCHAR(12) NOT NULL,
    content VARCHAR(5000) NOT NULL,
    mode VARCHAR(24) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE case_action (
    id VARCHAR(36) PRIMARY KEY,
    conversation_id VARCHAR(36) NOT NULL REFERENCES conversation(id) ON DELETE CASCADE,
    case_id VARCHAR(40) NOT NULL REFERENCES fraud_case(id),
    owner VARCHAR(80) NOT NULL,
    case_version INTEGER NOT NULL,
    status VARCHAR(20) NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE TABLE audit_event (
    id VARCHAR(36) PRIMARY KEY,
    actor VARCHAR(80) NOT NULL,
    action VARCHAR(40) NOT NULL,
    case_id VARCHAR(40),
    detail VARCHAR(1000) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX case_time_channel ON fraud_case(observed_at, channel);
CREATE INDEX conversation_owner ON conversation(owner, created_at);
CREATE INDEX audit_time ON audit_event(occurred_at);
