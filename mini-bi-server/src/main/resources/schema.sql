CREATE TABLE IF NOT EXISTS bi_datasource (
    ds_id        VARCHAR(64) PRIMARY KEY,
    ds_name      VARCHAR(128) NOT NULL,
    ds_type      VARCHAR(32) NOT NULL,
    jdbc_url     VARCHAR(512) NOT NULL,
    username     VARCHAR(128),
    password     VARCHAR(256),
    is_builtin   BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS bi_dataset (
    dset_id      VARCHAR(64) PRIMARY KEY,
    dset_name    VARCHAR(128) NOT NULL,
    ds_id        VARCHAR(64) NOT NULL DEFAULT 'builtin_duckdb',
    ds_type      VARCHAR(32) NOT NULL DEFAULT 'duckdb',
    master_table VARCHAR(128) NOT NULL,
    cfg_json     CLOB NOT NULL,
    updated_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE bi_dataset ADD COLUMN IF NOT EXISTS ds_id VARCHAR(64) NOT NULL DEFAULT 'builtin_duckdb';

CREATE TABLE IF NOT EXISTS bi_saved_report (
    report_id    VARCHAR(64) PRIMARY KEY,
    report_name  VARCHAR(128) NOT NULL,
    dset_id      VARCHAR(64) NOT NULL,
    query_json   CLOB NOT NULL,
    updated_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS bi_dashboard (
    dash_id      VARCHAR(64) PRIMARY KEY,
    dash_name    VARCHAR(128) NOT NULL,
    layout_json  CLOB NOT NULL,
    updated_at   TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS bi_user (
    user_id       VARCHAR(64) PRIMARY KEY,
    username      VARCHAR(64) NOT NULL UNIQUE,
    display_name  VARCHAR(128) NOT NULL,
    password_hash VARCHAR(256) NOT NULL,
    role          VARCHAR(32) NOT NULL DEFAULT 'ANALYST',
    enabled       BOOLEAN NOT NULL DEFAULT TRUE,
    updated_at    TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE IF NOT EXISTS bi_row_permission (
    perm_id        VARCHAR(64) PRIMARY KEY,
    user_id        VARCHAR(64) NOT NULL,
    dset_id        VARCHAR(64) NOT NULL,
    col_name       VARCHAR(128) NOT NULL,
    allowed_values VARCHAR(1024) NOT NULL,
    updated_at     TIMESTAMP DEFAULT CURRENT_TIMESTAMP
);
