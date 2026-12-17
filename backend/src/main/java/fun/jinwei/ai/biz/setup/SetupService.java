package fun.jinwei.ai.biz.setup;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.jinwei.ai.biz.exception.BizException;
import fun.jinwei.ai.biz.setup.DatabaseSettingsService.EffectiveDatabaseSettings;
import fun.jinwei.ai.biz.setup.SchemaMigrationRunner.MigrationScript;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * 安装 / 升级向导核心服务。
 *
 * <p>状态判定顺序：读取主库配置 → 连接探测 → 检查 schema 与元数据版本 →
 * 与当前应用内置的最高迁移版本比较。所有会修改数据库的操作都在单个事务中执行，
 * 失败整体回滚；只有首次安装阶段允许匿名访问写接口，升级阶段要求管理员登录。</p>
 */
@Slf4j
@Service
public class SetupService {

    /** 旧版本（引入安装向导前）数据库的基线 schema 版本 */
    private static final int LEGACY_BASELINE_VERSION = 1;
    private static final int PROBE_TIMEOUT_MS = 2500;
    private static final long CACHE_TTL_NON_READY_MS = 5_000;
    private static final long CACHE_TTL_READY_MS = 60_000;

    private final DatabaseSettingsService settingsService;
    private final DatabaseDialectRegistry dialectRegistry;
    private final DatabaseProbe probe;
    private final RuntimeDataSource runtimeDataSource;
    private final SchemaMigrationRunner migrationRunner;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;
    private final String appVersion;
    private final String schemaName;
    private final Path setupDir;
    private final Path markerFile;

    private final Object lock = new Object();
    private volatile SetupStatus cachedStatus;
    private volatile long cachedAt;

    public SetupService(
            DatabaseSettingsService settingsService,
            DatabaseDialectRegistry dialectRegistry,
            DatabaseProbe probe,
            RuntimeDataSource runtimeDataSource,
            SchemaMigrationRunner migrationRunner,
            PasswordEncoder passwordEncoder,
            ApplicationEventPublisher eventPublisher,
            ObjectMapper objectMapper,
            @Value("${app.version:1.0.0}") String appVersion) {
        this.settingsService = settingsService;
        this.dialectRegistry = dialectRegistry;
        this.probe = probe;
        this.runtimeDataSource = runtimeDataSource;
        this.migrationRunner = migrationRunner;
        this.passwordEncoder = passwordEncoder;
        this.eventPublisher = eventPublisher;
        this.objectMapper = objectMapper;
        this.appVersion = appVersion;
        this.schemaName = settingsService.getSchema();
        this.setupDir = settingsService.getSetupDir();
        this.markerFile = setupDir.resolve("installed.json");
    }

    /** 当前安装 / 升级状态（带短缓存，避免每次请求都探测数据库） */
    public SetupStatus getStatus() {
        SetupStatus snapshot = cachedStatus;
        if (snapshot != null && !expired(snapshot, cachedAt)) {
            return snapshot;
        }
        synchronized (lock) {
            snapshot = cachedStatus;
            if (snapshot != null && !expired(snapshot, cachedAt)) {
                return snapshot;
            }
            SetupStatus computed = computeStatus();
            cachedStatus = computed;
            cachedAt = System.currentTimeMillis();
            return computed;
        }
    }

    public boolean isReady() {
        return getStatus().getPhase() == SetupPhase.READY;
    }

    /** 测试目标数据库连接（不保存配置） */
    public SetupDatabaseTestResult testDatabase(SetupDatabaseRequest request) {
        EffectiveDatabaseSettings settings = settingsService.resolve(
                request.getDbType(), request.getJdbcUrl(), request.getUsername(), request.getPassword());
        return probe.test(settings);
    }

    /** 首次安装：保存连接配置 → 建表 → 创建首个管理员（单事务） */
    public SetupStatus install(SetupInstallRequest request) {
        validateAdminRequest(request);
        synchronized (lock) {
            SetupStatus current = computeStatus();
            cachedStatus = current;
            cachedAt = System.currentTimeMillis();
            if (current.getPhase() != SetupPhase.INSTALL) {
                throw new BizException(409, "当前系统状态为「" + phaseLabel(current.getPhase())
                        + "」，不能执行首次安装");
            }
            if (markerExists()) {
                throw new BizException(409, "检测到已有安装记录，不能通过公开向导重新初始化；"
                        + "请先确认原数据库状态或联系管理员");
            }

            EffectiveDatabaseSettings settings = settingsService.resolve(
                    request.getDbType(), request.getJdbcUrl(), request.getUsername(), request.getPassword());
            SetupDatabaseTestResult testResult = probe.test(settings);
            if (!testResult.isOk()) {
                throw new BizException(400, testResult.getMessage());
            }
            SetupDatabaseDialect dialect = dialectRegistry.require(settings.type());
            int targetVersion = migrationRunner.currentVersion(dialect);
            if (targetVersion <= 0) {
                throw new BizException(500, "未找到数据库初始化脚本，请检查应用包是否完整");
            }

            settingsService.save(settings);
            runtimeDataSource.reload();
            invalidateCache();

            List<MigrationScript> pending = migrationRunner.pending(dialect, 0);
            if (pending.isEmpty()) {
                throw new BizException(500, "未找到数据库初始化脚本，请检查应用包是否完整");
            }
            List<MigrationScript> applied = new ArrayList<>();
            try (Connection connection = runtimeDataSource.getConnection()) {
                connection.setAutoCommit(false);
                try {
                    applied.addAll(migrationRunner.apply(connection, dialect, schemaName, pending));
                    insertAdminUser(connection, request);
                    dialect.writeMeta(connection, schemaName, "installed_at", Instant.now().toString());
                    dialect.writeMeta(connection, schemaName, "installed_app_version", appVersion);
                    dialect.writeMeta(connection, schemaName, "schema_version", String.valueOf(targetVersion));
                    connection.commit();
                    log.info("平台首次安装完成: schema=V{}, admin={}",
                            targetVersion, request.getAdminUsername());
                } catch (BizException e) {
                    rollbackQuietly(connection);
                    invalidateCache();
                    throw e;
                } catch (Exception e) {
                    rollbackQuietly(connection);
                    invalidateCache();
                    throw new BizException(400, "初始化数据库失败（已回滚）: "
                            + SetupUtils.rootMessage(e));
                }
            } catch (SQLException e) {
                invalidateCache();
                throw new BizException(400, "连接数据库失败: " + SetupUtils.rootMessage(e));
            }

            writeMarker(targetVersion);
            log.info("首次安装应用迁移脚本: {}", migrationRunner.toInfos(applied));
            SetupStatus ready = computeStatus();
            cachedStatus = ready;
            cachedAt = System.currentTimeMillis();
            publishSetupCompleted();
            return ready;
        }
    }

    /** 升级：在单个事务中执行全部待应用迁移脚本 */
    public SetupUpgradeResult upgrade() {
        synchronized (lock) {
            SetupStatus current = computeStatus();
            cachedStatus = current;
            cachedAt = System.currentTimeMillis();
            if (current.getPhase() == SetupPhase.READY) {
                return SetupUpgradeResult.builder()
                        .schemaVersion(current.getCurrentSchemaVersion())
                        .appVersion(appVersion)
                        .appliedMigrations(new ArrayList<>())
                        .build();
            }
            if (current.getPhase() != SetupPhase.UPGRADE) {
                throw new BizException(409, "当前系统状态为「" + phaseLabel(current.getPhase())
                        + "」，不需要执行升级");
            }
            DatabaseSettingsService.LoadResult loaded = settingsService.load();
            if (loaded.error() != null) {
                throw new BizException(400, loaded.error());
            }
            EffectiveDatabaseSettings settings = loaded.settings();
            SetupDatabaseDialect dialect = dialectRegistry.require(settings.type());
            int installedVersion = current.getInstalledSchemaVersion() != null
                    ? current.getInstalledSchemaVersion() : LEGACY_BASELINE_VERSION;
            int targetVersion = current.getCurrentSchemaVersion();
            List<MigrationScript> pending = migrationRunner.pending(dialect, installedVersion);
            if (pending.isEmpty()) {
                throw new BizException(409, "没有待执行的升级脚本");
            }
            List<MigrationScript> applied = new ArrayList<>();
            try (Connection connection = runtimeDataSource.getConnection()) {
                connection.setAutoCommit(false);
                try {
                    applied.addAll(migrationRunner.apply(connection, dialect, schemaName, pending));
                    dialect.writeMeta(connection, schemaName, "installed_app_version", appVersion);
                    dialect.writeMeta(connection, schemaName, "schema_version", String.valueOf(targetVersion));
                    connection.commit();
                    log.info("平台数据库升级完成: V{} → V{}", installedVersion, targetVersion);
                } catch (Exception e) {
                    rollbackQuietly(connection);
                    invalidateCache();
                    throw new BizException(400, "数据库升级失败（已回滚）: "
                            + SetupUtils.rootMessage(e));
                }
            } catch (SQLException e) {
                invalidateCache();
                throw new BizException(400, "连接数据库失败: " + SetupUtils.rootMessage(e));
            }

            writeMarker(targetVersion);
            cachedStatus = computeStatus();
            cachedAt = System.currentTimeMillis();
            publishSetupCompleted();
            return SetupUpgradeResult.builder()
                    .schemaVersion(targetVersion)
                    .appVersion(appVersion)
                    .appliedMigrations(migrationRunner.toInfos(applied))
                    .build();
        }
    }

    // -------------------------------------------------------------------------

    private SetupStatus computeStatus() {
        DatabaseSettingsService.LoadResult loaded = settingsService.load();
        EffectiveDatabaseSettings db = loaded.settings();
        SetupDatabaseDialect dialect = dialectRegistry.find(db.type());

        SetupStatus.SetupStatusBuilder builder = SetupStatus.builder()
                .appVersion(appVersion)
                .database(toDatabaseInfo(db))
                .databaseTypes(dialectRegistry.options());

        if (loaded.error() != null) {
            return builder.phase(SetupPhase.DATABASE_UNAVAILABLE)
                    .message(loaded.error())
                    .build();
        }
        if (dialect == null) {
            SetupDatabaseType known = SetupDatabaseType.fromType(db.type());
            String label = known != null ? known.getLabel() : db.type();
            return builder.phase(SetupPhase.INCOMPATIBLE)
                    .message("当前应用暂不支持主库类型「" + label + "」，请使用 PostgreSQL 或等待后续版本")
                    .build();
        }

        int currentVersion = migrationRunner.currentVersion(dialect);
        builder.currentSchemaVersion(currentVersion);
        boolean installedMarker = markerExists();

        Inspection inspection;
        try {
            inspection = probe.withConnection(db, PROBE_TIMEOUT_MS,
                    connection -> inspect(connection, dialect));
        } catch (Exception e) {
            String message = "无法连接平台数据库: " + SetupUtils.rootMessage(e);
            if (installedMarker) {
                return builder.phase(SetupPhase.DATABASE_UNAVAILABLE)
                        .databaseReachable(false)
                        .message(message)
                        .build();
            }
            return builder.phase(SetupPhase.INSTALL)
                    .databaseReachable(false)
                    .message(message)
                    .build();
        }

        if (inspection.error() != null) {
            return builder.phase(SetupPhase.DATABASE_UNAVAILABLE)
                    .databaseReachable(true)
                    .message("数据库检查失败: " + inspection.error())
                    .build();
        }
        builder.databaseReachable(true).schemaInitialized(inspection.coreTables());

        if (!inspection.coreTables()) {
            if (installedMarker) {
                return builder.phase(SetupPhase.DATABASE_UNAVAILABLE)
                        .message("检测到安装记录，但数据库中未找到平台数据表。请检查数据库连接或先恢复原数据库；"
                                + "确认要重新安装时，请删除 data/setup/installed.json 后刷新页面")
                        .build();
            }
            return builder.phase(SetupPhase.INSTALL)
                    .message("尚未初始化，请完成数据库配置与管理员的创建")
                    .build();
        }

        if (inspection.invalidVersion() != null) {
            return builder.phase(SetupPhase.INCOMPATIBLE)
                    .message("数据库 schema_version 非法: " + inspection.invalidVersion())
                    .build();
        }
        int installedVersion = inspection.installedVersion() != null
                ? inspection.installedVersion() : LEGACY_BASELINE_VERSION;
        builder.installedSchemaVersion(installedVersion);

        if (installedVersion > currentVersion) {
            return builder.phase(SetupPhase.INCOMPATIBLE)
                    .message("数据库版本 V" + installedVersion + " 高于当前应用支持的 V"
                            + currentVersion + "，请升级应用")
                    .build();
        }
        if (installedVersion < currentVersion) {
            List<MigrationScript> pending = migrationRunner.pending(dialect, installedVersion);
            builder.pendingMigrations(new ArrayList<>(migrationRunner.toInfos(pending)));
            return builder.phase(SetupPhase.UPGRADE)
                    .message("检测到数据库需要升级: V" + installedVersion + " → V" + currentVersion)
                    .build();
        }

        ensureMarker(currentVersion);
        return builder.phase(SetupPhase.READY)
                .message("数据库已就绪，可以正常使用")
                .build();
    }

    private Inspection inspect(Connection connection, SetupDatabaseDialect dialect) {
        try {
            boolean schemaExists = dialect.schemaExists(connection, schemaName);
            boolean coreTables = dialect.coreTablesExist(connection, schemaName);
            Integer installedVersion = null;
            String invalidVersion = null;
            if (coreTables) {
                String raw = dialect.readSchemaVersion(connection, schemaName);
                if (raw != null && !raw.isBlank()) {
                    try {
                        installedVersion = Integer.valueOf(raw.trim());
                    } catch (NumberFormatException e) {
                        invalidVersion = raw.trim();
                    }
                }
            }
            return new Inspection(schemaExists, coreTables, installedVersion, invalidVersion, null);
        } catch (Exception e) {
            return new Inspection(false, false, null, null, SetupUtils.rootMessage(e));
        }
    }

    private DatabaseInfo toDatabaseInfo(EffectiveDatabaseSettings db) {
        SetupDatabaseType type = SetupDatabaseType.fromType(db.type());
        return DatabaseInfo.builder()
                .type(db.type())
                .label(type != null ? type.getLabel() : db.type())
                .jdbcUrl(db.jdbcUrl())
                .username(db.username())
                .schema(schemaName)
                .source(db.source())
                .passwordConfigured(db.passwordConfigured())
                .driverClassName(db.driverClassName())
                .build();
    }

    private void insertAdminUser(Connection connection, SetupInstallRequest request) throws SQLException {
        String users = SetupUtils.quoteIdentifier(schemaName) + ".ba_users";
        try (PreparedStatement check = connection.prepareStatement(
                "SELECT 1 FROM " + users + " WHERE username = ? OR email = ? LIMIT 1")) {
            check.setString(1, request.getAdminUsername().trim());
            check.setString(2, request.getAdminEmail().trim());
            try (ResultSet rs = check.executeQuery()) {
                if (rs.next()) {
                    throw new BizException(409, "管理员用户名或邮箱已存在");
                }
            }
        }
        String insert = "INSERT INTO " + users
                + " (username, email, password_hash, role_type, created_at, updated_at) "
                + "VALUES (?, ?, ?, 'admin', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)";
        try (PreparedStatement ps = connection.prepareStatement(insert)) {
            ps.setString(1, request.getAdminUsername().trim());
            ps.setString(2, request.getAdminEmail().trim());
            ps.setString(3, passwordEncoder.encode(request.getAdminPassword()));
            ps.executeUpdate();
        }
    }

    private void validateAdminRequest(SetupInstallRequest request) {
        if (request == null) {
            throw new BizException(400, "安装请求不能为空");
        }
        String username = request.getAdminUsername() == null ? "" : request.getAdminUsername().trim();
        String email = request.getAdminEmail() == null ? "" : request.getAdminEmail().trim();
        String password = request.getAdminPassword();
        if (username.length() < 3 || username.length() > 50) {
            throw new BizException(400, "管理员用户名长度需为 3-50 个字符");
        }
        if (email.isEmpty() || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            throw new BizException(400, "管理员邮箱格式不正确");
        }
        if (password == null || password.length() < 6 || password.length() > 100) {
            throw new BizException(400, "管理员密码长度需为 6-100 个字符");
        }
    }

    private void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
        } catch (Exception ignored) {
            // 回滚失败不覆盖原始异常
        }
    }

    private void invalidateCache() {
        cachedStatus = null;
    }

    private boolean expired(SetupStatus status, long timestamp) {
        long ttl = status.getPhase() == SetupPhase.READY
                ? CACHE_TTL_READY_MS : CACHE_TTL_NON_READY_MS;
        return System.currentTimeMillis() - timestamp >= ttl;
    }

    private boolean markerExists() {
        return Files.isRegularFile(markerFile);
    }

    private void ensureMarker(int schemaVersion) {
        if (!Files.isRegularFile(markerFile)) {
            writeMarker(schemaVersion);
        }
    }

    private void writeMarker(int schemaVersion) {
        try {
            Files.createDirectories(setupDir);
            InstalledMarker marker = new InstalledMarker(
                    schemaVersion, appVersion, Instant.now().toString());
            String json = objectMapper.writeValueAsString(marker);
            Path temp = Files.createTempFile(setupDir, "installed-", ".json.tmp");
            try {
                Files.writeString(temp, json, StandardCharsets.UTF_8);
                applyOwnerOnlyPermissions(temp);
                try {
                    Files.move(temp, markerFile, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, markerFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (Exception e) {
            log.warn("写入安装完成标记失败（不影响系统运行）: {}", e.getMessage());
        }
    }

    private void applyOwnerOnlyPermissions(Path file) {
        try {
            Set<PosixFilePermission> perms = EnumSet.of(
                    PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
            Files.setPosixFilePermissions(file, perms);
        } catch (Exception ignored) {
            // 非 POSIX 文件系统忽略
        }
    }

    private void publishSetupCompleted() {
        try {
            eventPublisher.publishEvent(new SetupCompletedEvent(SetupPhase.READY));
        } catch (Exception e) {
            log.warn("安装 / 升级后的初始化任务执行失败（不影响已提交的数据）: {}",
                    e.getMessage(), e);
        }
    }

    private String phaseLabel(SetupPhase phase) {
        return switch (phase) {
            case INSTALL -> "首次安装";
            case UPGRADE -> "待升级";
            case READY -> "已就绪";
            case DATABASE_UNAVAILABLE -> "数据库不可用";
            case INCOMPATIBLE -> "版本不兼容";
        };
    }

    private record Inspection(
            boolean schemaExists,
            boolean coreTables,
            Integer installedVersion,
            String invalidVersion,
            String error) {
    }

    /** 安装完成后写入本地标记：数据库异常时据此阻止匿名重新安装 */
    public record InstalledMarker(int schemaVersion, String appVersion, String installedAt) {
    }
}
