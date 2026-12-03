-- Reference schema. Runtime runs exactly these statements (SqliteStorageBackend.SCHEMA); SchemaTest keeps them in sync.
CREATE TABLE IF NOT EXISTS eligibility(player_uuid TEXT PRIMARY KEY,mod_status TEXT NOT NULL,active_until INTEGER NOT NULL,paused INTEGER NOT NULL DEFAULT 0,auto_renew INTEGER NOT NULL DEFAULT 0,last_key TEXT NOT NULL,updated_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS operations(operation_key TEXT PRIMARY KEY,player_uuid TEXT NOT NULL,created_at INTEGER NOT NULL);
CREATE TABLE IF NOT EXISTS payment_ledger(operation_key TEXT PRIMARY KEY,player_uuid TEXT NOT NULL,kind TEXT NOT NULL,amount REAL NOT NULL,state TEXT NOT NULL CHECK(state IN ('PREPARED','PROCESSING','CHARGED','APPLIED','FAILED','REFUNDED','RECONCILE')),detail TEXT NOT NULL,updated_at INTEGER NOT NULL);
