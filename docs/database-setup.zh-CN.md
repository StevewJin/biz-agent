# 数据库与部署

[English](database-setup.md) · **简体中文**

## 一、可视化安装 / 升级向导

部署后首次访问会根据当前状态自动分流：

| 状态 | 判定方式 | 行为 |
|---|---|---|
| 首次安装 | 数据库中没有平台数据表（`ba_users`）且本地没有安装标记 | 跳转到 `/setup`，填写数据库、创建首个管理员，并在单个事务中初始化全部表结构 |
| 升级 | 已有平台数据表，但记录的 schema 版本低于当前应用内置版本 | 跳转到 `/setup`，管理员登录后执行待应用的迁移脚本 |
| 已就绪 | schema 版本一致 | 正常进入应用 |
| 数据库不可用 | 存在安装标记，但数据库无法连接或检查失败 | 展示阻塞页，禁止匿名重新安装 |
| 不兼容 | 数据库 schema 版本高于当前应用，或数据库类型暂不支持 | 展示阻塞页 |

- **表结构来源**：版本化脚本位于 `backend/src/main/resources/db/<dialect>/V<n>__<desc>.sql`（当前为 `db/postgresql/`）；`bi.ba_system_meta.schema_version` 记录已安装版本。JPA 为 `ddl-auto=none`，应用启动不会改表；首次安装与升级都在单个数据库事务中执行待应用的脚本，失败时整体回滚。
- 引入向导之前就已建好的数据库没有 `ba_system_meta`，会被视为 schema V1 并提示升级。
- **`data/setup/database.json`**：安装向导保存的主库连接配置，口令使用主密钥 AES 加密保存，绝不明文落盘。该文件优先于 `BIZAGENT_DB_*` 环境变量；删除后回退到环境变量。
- **`data/setup/installed.json`**：安装完成标记。若它存在但数据库丢失，公开向导会拒绝重新安装；请先恢复数据库，或在确认并备份后手工删除该标记。
- **安全约束**：`GET /api/setup/status` 公开；首次安装只在状态为 `INSTALL` 且无安装标记时开放；升级必须管理员登录；数据库连接测试仅在首次安装阶段公开，其余阶段要求管理员。未就绪时，管理页面统一跳转到 `/setup`，普通业务 API 返回 `503`；公开分享与网页嵌入接口保持可用。
- **多数据库支持**：安装向导与迁移执行器基于 `SetupDatabaseDialect` 扩展点（`fun.jinwei.ai.biz.setup`）。当前主库仅支持 PostgreSQL，MySQL / Oracle / SQL Server 作为规划项展示。接入新的主库还需要提供对应的 JPA/Hibernate 方言、schema 脚本与驱动依赖。

### 手工初始化（可选）

如需手工建表，执行最新 DDL 后访问应用即可，向导会识别已写入的 schema 版本并跳过安装：

```bash
createdb bizagent
psql -h <host> -U <user> -d bizagent -f backend/schema.sql
```

| 项目 | 值 |
|---|---|
| schema | `bi` |
| 表前缀 | `ba_` |
| 应用迁移脚本 | `backend/src/main/resources/db/postgresql/V*.sql` |
| 手工建表脚本 | `backend/schema.sql`（完整建表脚本，需与最新表结构保持同步） |
| 容器手工初始化脚本 | `docker/postgres/init/01-schema.sql`（`docker-compose.yml` 默认不再挂载） |

修改表结构时，请同步更新迁移脚本与上述手工建表副本。

## 二、环境变量

| 变量 | 说明 | 默认值 |
|---|---|---|
| `BIZAGENT_DB_URL` | 主库连接串 | `jdbc:postgresql://localhost:5432/bizagent` |
| `BIZAGENT_DB_USERNAME` / `BIZAGENT_DB_PASSWORD` | 主库账号 | `bizagent` |
| `BIZAGENT_DB_DRIVER` | 主库驱动类 | `org.postgresql.Driver` |
| `BIZAGENT_SETUP_DIR` | 向导文件目录（`database.json`、`installed.json`） | `${BIZAGENT_DATA_DIR}/setup` |
| `BIZAGENT_MASTER_KEY` | AES 主密钥（Base64/Hex，32 字节） | 留空则生成 `data/master.key` |
| `BIZAGENT_DATA_DIR` | 运行数据目录 | `./data` |
| `BIZAGENT_EXT_HOME` | 扩展包安装目录 | `./data/extensions` |
| `BIZAGENT_DRIVER_DIR` | 外部 JDBC 驱动目录 | `./data/drivers` |
| `BIZAGENT_JWT_SECRET` | JWT 签名密钥（Base64，解码后 ≥ 64 字节） | 内置开发默认值，生产必改 |
| `BIZAGENT_CORS_ORIGINS` | 允许跨域的前端地址，逗号分隔 | 空（仅同源） |
| `BIZAGENT_OUTBOUND_HOSTS` | 接口调用放行的内网主机白名单 | 空（内网全禁） |
| `APP_EXPORT_DIR` | 导出目录 | `./data/exports`，不可写时回退临时目录 |
| `DEEPSEEK_API_KEY` / `DEEPSEEK_BASE_URL` / `DEEPSEEK_MODEL` | 默认 LLM 供应商 | `https://api.deepseek.com` / `deepseek-flash` |
| `BIZAGENT_LOG_LEVEL` | 应用日志级别 | `INFO` |
| `BIZAGENT_LOG_RAW_PAYLOAD` | 是否打印完整 LLM 报文 | `false` |

> 主密钥务必离线备份。轮换主密钥需要重新录入所有 LLM API Key、数据源密码与接口鉴权配置。

## 三、管理员账号

首次安装向导会创建首个管理员账号。对于引入向导之前就已建好的数据库，升级时需使用已有管理员账号登录；如尚无管理员，可先用 SQL 提升角色，再重新登录生效（JWT 内携带角色）：

```sql
UPDATE bi.ba_users SET role_type = 'admin' WHERE username = 'your-name';
```

管理员能力：

- 导入 / 卸载扩展包（含 jar 代码插件）
- 修改系统内置技能包（`owner_id IS NULL`）
- 管理他人创建的数据源、接口、智能体

## 四、本地运行

```bash
# JDK 22+；也可将 JDK 解压到项目根目录（jdk-*），脚本会自动使用
export JAVA_HOME=/path/to/jdk-22
./backend/mvnw -f pom.xml -pl backend -am package -DskipTests
java -jar backend/target/backend-1.0.0.jar
```

前端开发模式：

```bash
cd frontend && npm install && npm run dev   # 5173，/api 与 /ws 代理到 8080
```

生产打包（前端产物并入 jar）：

```bash
./build.sh
./start.sh          # 读取项目根目录 .env
```

## 五、容器化

```bash
cp .env.example .env
docker compose up -d --build
```

- `postgres` 以空库启动，应用通过安装向导完成建表与首个管理员创建
- `app` 挂载 `./data` 持久化主密钥、向导文件、扩展包与导出文件
- 访问 <http://localhost:8080> 按向导完成初始化
- 健康检查：`GET /actuator/health`

## 六、容量与数据保留

- 工具审计写在 `ba_tool_invocations`，按合规要求定期清理或归档
- 思维链条目 `ba_thinking_chain_entries` 增长最快，可按 `created_at` 分区或定期删除
- 数据源表结构缓存（`ba_datasource_tables` / `ba_datasource_columns`）在「同步表结构」时全量刷新
- 扩展包升级：导入同 `code` 的新版本即可，旧版本目录自动清理
