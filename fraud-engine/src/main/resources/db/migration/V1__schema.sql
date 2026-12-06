CREATE TABLE transactions (
    id               VARCHAR(64) PRIMARY KEY,
    channel          VARCHAR(32)  NOT NULL,
    source_format    VARCHAR(16)  NOT NULL,
    customer_id      VARCHAR(64)  NOT NULL,
    masked_pan       VARCHAR(32),
    amount           NUMERIC(18,2) NOT NULL,
    amount_eur       NUMERIC(18,2) NOT NULL,
    currency         VARCHAR(3)   NOT NULL,
    country          VARCHAR(2),
    merchant_name    VARCHAR(128),
    mcc              VARCHAR(4),
    beneficiary_iban VARCHAR(34),
    beneficiary_name VARCHAR(140),
    device_id        VARCHAR(64),
    ip_address       VARCHAR(64),
    tx_time          TIMESTAMPTZ  NOT NULL,
    processed_at     TIMESTAMPTZ  NOT NULL,
    latency_ms       INTEGER      NOT NULL,
    score            INTEGER      NOT NULL,
    decision         VARCHAR(16)  NOT NULL,
    test_label       VARCHAR(64)
);
CREATE INDEX idx_tx_time ON transactions (tx_time DESC);
CREATE INDEX idx_tx_customer ON transactions (customer_id, tx_time DESC);
CREATE INDEX idx_tx_decision ON transactions (decision, tx_time DESC);

CREATE TABLE rule_hit (
    id             BIGSERIAL PRIMARY KEY,
    transaction_id VARCHAR(64) NOT NULL REFERENCES transactions (id) ON DELETE CASCADE,
    rule           VARCHAR(48) NOT NULL,
    severity       INTEGER     NOT NULL,
    weight         DOUBLE PRECISION NOT NULL,
    contribution   DOUBLE PRECISION NOT NULL,
    detail         VARCHAR(512)
);
CREATE INDEX idx_hit_tx ON rule_hit (transaction_id);
CREATE INDEX idx_hit_rule ON rule_hit (rule);

CREATE TABLE alerts (
    id             BIGSERIAL PRIMARY KEY,
    transaction_id VARCHAR(64) NOT NULL UNIQUE REFERENCES transactions (id) ON DELETE CASCADE,
    customer_id    VARCHAR(64) NOT NULL,
    status         VARCHAR(24) NOT NULL,
    decision       VARCHAR(16) NOT NULL,
    score          INTEGER     NOT NULL,
    amount_eur     NUMERIC(18,2) NOT NULL,
    created_at     TIMESTAMPTZ NOT NULL,
    updated_at     TIMESTAMPTZ NOT NULL,
    assigned_to    VARCHAR(64),
    resolved_by    VARCHAR(64),
    note           VARCHAR(1000)
);
CREATE INDEX idx_alert_status ON alerts (status, created_at DESC);

CREATE TABLE rule_config (
    code        VARCHAR(48) PRIMARY KEY,
    description VARCHAR(256) NOT NULL,
    enabled     BOOLEAN NOT NULL DEFAULT TRUE,
    weight      DOUBLE PRECISION NOT NULL,
    threshold1  DOUBLE PRECISION NOT NULL,
    threshold2  DOUBLE PRECISION NOT NULL
);

CREATE TABLE list_entry (
    id         BIGSERIAL PRIMARY KEY,
    list_type  VARCHAR(16) NOT NULL,
    entry_type VARCHAR(16) NOT NULL,
    value      VARCHAR(128) NOT NULL,
    reason     VARCHAR(256),
    created_by VARCHAR(64),
    created_at TIMESTAMPTZ NOT NULL,
    UNIQUE (list_type, entry_type, value)
);

CREATE TABLE audit_log (
    id      BIGSERIAL PRIMARY KEY,
    ts      TIMESTAMPTZ NOT NULL,
    actor   VARCHAR(64) NOT NULL,
    action  VARCHAR(64) NOT NULL,
    details VARCHAR(1000)
);

CREATE TABLE app_user (
    username      VARCHAR(64) PRIMARY KEY,
    password_hash VARCHAR(100) NOT NULL,
    role          VARCHAR(16) NOT NULL
);

INSERT INTO rule_config (code, description, enabled, weight, threshold1, threshold2) VALUES
 ('VELOCITY',            'Troppe transazioni ravvicinate (t1 = n. in 10 min, t2 = n. in 1 h)', TRUE, 1.0, 5, 15),
 ('CARD_TESTING',        'Molti micro-importi e-commerce (t1 = n. minimo in 10 min)',          TRUE, 1.0, 3, 0),
 ('AMOUNT_ANOMALY',      'Importo anomalo vs storico (t1 = z-score, t2 = multiplo del massimo storico)', TRUE, 0.8, 3, 3),
 ('IMPOSSIBLE_TRAVEL',   'Spostamento tra paesi troppo veloce (t1 = km/h massimi plausibili)', TRUE, 1.0, 900, 0),
 ('HIGH_RISK_COUNTRY',   'Paese a rischio non abituale per il cliente',                        TRUE, 0.7, 0, 0),
 ('HIGH_RISK_MCC',       'Categoria merchant a rischio (t1 = importo EUR che aggrava)',        TRUE, 0.6, 300, 0),
 ('NEW_DEVICE_IP',       'Device mai visto e/o IP anonimizzato (proxy/Tor)',                   TRUE, 0.7, 0, 0),
 ('NIGHT_UNUSUAL_HOUR',  'Ora notturna inusuale per il cliente (t1 = % storica massima)',     TRUE, 0.4, 2, 0),
 ('NEW_BENEFICIARY_HIGH','Bonifico verso nuovo beneficiario con importo alto (t1 = EUR)',     TRUE, 0.9, 1000, 0),
 ('MULE_PATTERN',        'Beneficiario che riceve da molti ordinanti diversi (t1 = n. ordinanti 24h)', TRUE, 1.0, 4, 0),
 ('STRUCTURING',         'Bonifici frazionati appena sotto soglia (t1 = soglia EUR, t2 = n. minimo)', TRUE, 0.9, 1000, 3),
 ('ACCOUNT_TAKEOVER',    'Cambio credenziali recente + disposizione anomala (t1 = ore finestra)', TRUE, 1.0, 24, 0),
 ('ROUND_AMOUNT_DRAIN',  'Importi tondi ripetuti (t1 = importo minimo EUR, t2 = n. minimo)',   TRUE, 0.7, 500, 2),
 ('CNP_NO_3DS',          'E-commerce senza SCA/3DS oltre soglia (t1 = EUR)',                   TRUE, 0.5, 150, 0);
