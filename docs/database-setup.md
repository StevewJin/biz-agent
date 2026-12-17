# Database and Deployment

**English** · [简体中文](database-setup.zh-CN.md)

## 1. Visual Setup and Upgrade Wizard

The first visit after deployment decides what to show:

| State | Detection | Behavior |
|---|---|---|
| First install | No platform tables (`ba_users`) and no local install marker | Redirect to `/setup`; configure the database, create the first administrator, and initialize the schema in one transaction |
| Upgrade | Platform tables exist, but the stored schema version is lower than the version shipped in the app | Redirect to `/setup`; an administrator signs in and applies the pending migration scripts |
| Ready | Schema versions match | Normal application |
| Database unavailable | Install marker exists, but the database cannot be reached or inspected | Blocking page; anonymous reinstall is refused |
| Incompatible | Database schema is newer than the app or uses an unsupported database type | Blocking page |

- **Schema source of truth**: versioned scripts in `backend/src/main/resources/db/<dialect>/V<n>__<desc>.sql` (currently `db/postgresql/`). `bi.ba_system_meta.schema_version` records the installed version. JPA runs with `ddl-auto=none`; app startup never alters tables. Every fresh install or upgrade executes pending scripts inside a single database transaction, so a failure rolls back completely.
- Existing databases created before the wizard existed have no `ba_system_meta`; they are treated as schema V1 and appear as requiring an upgrade.
- **`data/setup/database.json`**: main database connection saved by the wizard. The password is AES-encrypted with the master key and is never stored in plaintext. This file takes precedence over `BIZAGENT_DB_*` environment variables; delete it to fall back to the environment.
- **`data/setup/installed.json`**: install-complete marker. If it exists and the database is later lost, the public wizard refuses to reinstall; restore the database, or delete the marker deliberately after backing up.
- **Security**: `GET /api/setup/status` is public. Completion of first install is open only while the state is `INSTALL` and no install marker exists; upgrades require an administrator login; connection testing is public only during first install. While the system is not ready, admin pages redirect to `/setup` and ordinary business APIs return `503`; public share and embed endpoints stay available.
- **Multiple databases**: the wizard and migration runner are built around the `SetupDatabaseDialect` extension point (`fun.jinwei.ai.biz.setup`). PostgreSQL is the only supported main database today; MySQL, Oracle, and SQL Server are shown as planned. Supporting another main database also requires a matching JPA/Hibernate dialect, schema scripts, and driver dependency.

### Manual initialization (optional)

If you prefer to initialize the database by hand, run the latest DDL and visit the app; the wizard detects the recorded schema version and skips installation:

```bash
createdb bizagent
psql -h <host> -U <user> -d bizagent -f backend/schema.sql
```

| Item | Value |
|---|---|
| Schema | `bi` |
| Table prefix | `ba_` |
| App migration scripts | `backend/src/main/resources/db/postgresql/V*.sql` |
| Manual DDL script | `backend/schema.sql` (complete DDL for manual use; keep in sync with the latest schema) |
| Container manual init script | `docker/postgres/init/01-schema.sql` (not mounted by default in `docker-compose.yml`) |

Keep the manual DDL copies and the latest baseline migration in sync whenever the schema changes.

## 2. Environment Variables

| Variable | Description | Default |
|---|---|---|
| `BIZAGENT_DB_URL` | Main database URL | `jdbc:postgresql://localhost:5432/bizagent` |
| `BIZAGENT_DB_USERNAME` / `BIZAGENT_DB_PASSWORD` | Main database credentials | `bizagent` |
| `BIZAGENT_DB_DRIVER` | JDBC driver class | `org.postgresql.Driver` |
| `BIZAGENT_SETUP_DIR` | Wizard files (`database.json`, `installed.json`) | `${BIZAGENT_DATA_DIR}/setup` |
| `BIZAGENT_MASTER_KEY` | AES master key (Base64/Hex, 32 bytes) | empty → generates `data/master.key` |
| `BIZAGENT_DATA_DIR` | Runtime data directory | `./data` |
| `BIZAGENT_EXT_HOME` | Extension install directory | `./data/extensions` |
| `BIZAGENT_DRIVER_DIR` | External JDBC driver directory | `./data/drivers` |
| `BIZAGENT_JWT_SECRET` | JWT signing key (Base64, ≥ 64 bytes decoded) | built-in dev default, must change in production |
| `BIZAGENT_CORS_ORIGINS` | Allowed frontend origins, comma separated | empty (same origin only) |
| `BIZAGENT_OUTBOUND_HOSTS` | Allow-list of private hosts for API tools | empty (all private hosts blocked) |
| `APP_EXPORT_DIR` | Export directory | `./data/exports`, falls back to temp dir |
| `DEEPSEEK_API_KEY` / `DEEPSEEK_BASE_URL` / `DEEPSEEK_MODEL` | Default LLM provider | `https://api.deepseek.com` / `deepseek-flash` |
| `BIZAGENT_LOG_LEVEL` | Application log level | `INFO` |
| `BIZAGENT_LOG_RAW_PAYLOAD` | Whether to dump raw LLM payloads | `false` |

> Back up the master key offline. Rotating it requires re-entering every LLM API key, datasource password, and API auth config.

## 3. Administrator Account

The install wizard creates the first administrator account. For databases created before the wizard existed, sign in with an existing administrator to run the upgrade. If no administrator exists yet, promote an account with SQL and sign in again (the role is embedded in the JWT):

```sql
UPDATE bi.ba_users SET role_type = 'admin' WHERE username = 'your-name';
```

Administrators can:

- Import / uninstall extension packs (including jar code plugins)
- Edit builtin skill packs (`owner_id IS NULL`)
- Manage datasources, APIs, and agents created by others

## 4. Running Locally

```bash
# JDK 22+; you may also unpack a JDK into the project root (jdk-*) and the scripts will pick it up
export JAVA_HOME=/path/to/jdk-22
./backend/mvnw -f pom.xml -pl backend -am package -DskipTests
java -jar backend/target/backend-1.0.0.jar
```

Frontend in dev mode:

```bash
cd frontend && npm install && npm run dev   # 5173, /api and /ws proxied to 8080
```

Production build (frontend bundled into the jar):

```bash
./build.sh
./start.sh          # reads .env from the project root
```

## 5. Containers

```bash
cp .env.example .env
docker compose up -d --build
```

- `postgres` starts with an empty database; the app creates the schema and first administrator through the wizard
- `app` mounts `./data` to persist the master key, wizard files, extension packs, and exports
- Open <http://localhost:8080> and follow the setup wizard
- Health check: `GET /actuator/health`

## 6. Capacity and Data Retention

- Tool audits are stored in `ba_tool_invocations`; archive or prune them according to your compliance policy
- `ba_thinking_chain_entries` grows the fastest; consider partitioning by `created_at` or periodic deletion
- The datasource schema cache (`ba_datasource_tables` / `ba_datasource_columns`) is fully refreshed on "Sync schema"
- Upgrading an extension pack: import a new version with the same `code`; the old version directory is cleaned up automatically
