package fun.jinwei.ai.biz.setup;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.jinwei.ai.biz.exception.BizException;
import fun.jinwei.ai.biz.service.encryption.EncryptionService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/**
 * 主库连接配置的读取与持久化。
 *
 * <p>优先级：安装向导保存的 {@code data/setup/database.json} &gt; 环境变量 / 默认配置。
 * 配置文件中仅保存 AES 加密后的口令，绝不明文落盘。</p>
 */
@Slf4j
@Service
public class DatabaseSettingsService {

    private final ObjectMapper objectMapper;
    private final EncryptionService encryptionService;
    private final DatabaseDialectRegistry dialectRegistry;
    private final Path setupDir;
    private final Path configFile;
    private final String schema;
    private final EffectiveDatabaseSettings envDefaults;

    public DatabaseSettingsService(
            ObjectMapper objectMapper,
            EncryptionService encryptionService,
            DatabaseDialectRegistry dialectRegistry,
            @Value("${app.setup.dir}") String setupDir,
            @Value("${app.database.schema:bi}") String schema,
            @Value("${spring.datasource.url}") String defaultUrl,
            @Value("${spring.datasource.username}") String defaultUsername,
            @Value("${spring.datasource.password:}") String defaultPassword,
            @Value("${spring.datasource.driver-class-name:}") String defaultDriver) {
        this.objectMapper = objectMapper;
        this.encryptionService = encryptionService;
        this.dialectRegistry = dialectRegistry;
        this.setupDir = Paths.get(setupDir).toAbsolutePath().normalize();
        this.configFile = this.setupDir.resolve("database.json");
        this.schema = schema;
        String type = inferType(defaultUrl, defaultDriver);
        this.envDefaults = new EffectiveDatabaseSettings(
                type, defaultUrl, defaultUsername, defaultPassword == null ? "" : defaultPassword,
                defaultDriver, "environment");
    }

    public Path getSetupDir() {
        return setupDir;
    }

    public String getSchema() {
        return schema;
    }

    public boolean configFileExists() {
        return Files.isRegularFile(configFile);
    }

    /**
     * 读取当前生效配置；配置文件异常时回退到环境变量，并把错误信息返回给向导展示。
     */
    public LoadResult load() {
        if (!Files.isRegularFile(configFile)) {
            return new LoadResult(envDefaults, null);
        }
        try {
            StoredDatabaseConfig stored = objectMapper.readValue(configFile.toFile(), StoredDatabaseConfig.class);
            if (stored == null || isBlank(stored.type()) || isBlank(stored.jdbcUrl())
                    || stored.passwordEncrypted() == null) {
                throw new IOException("配置文件缺少必要字段");
            }
            String password = encryptionService.decrypt(stored.passwordEncrypted());
            EffectiveDatabaseSettings settings = new EffectiveDatabaseSettings(
                    stored.type().trim().toLowerCase(Locale.ROOT),
                    stored.jdbcUrl().trim(),
                    stored.username() == null ? "" : stored.username().trim(),
                    password == null ? "" : password,
                    stored.driverClassName(),
                    "config-file");
            return new LoadResult(settings, null);
        } catch (Exception e) {
            log.error("读取安装向导数据库配置失败 {}: {}", configFile, e.getMessage());
            return new LoadResult(envDefaults,
                    "数据库配置文件无法读取或解密（主密钥可能已变更），请恢复主密钥或移除 "
                            + "data/setup/database.json 后重试");
        }
    }

    /**
     * 校验并补全向导输入的连接参数（口令留空时沿用当前生效口令）。
     */
    public EffectiveDatabaseSettings resolve(String dbType, String jdbcUrl, String username, String password) {
        String typeValue = isBlank(dbType) ? inferType(jdbcUrl, null) : dbType;
        SetupDatabaseType type = SetupDatabaseType.fromType(typeValue);
        if (type == null) {
            throw new BizException(400, "不支持的数据库类型: " + dbType);
        }
        SetupDatabaseDialect dialect = dialectRegistry.require(type.getType());
        String url = jdbcUrl == null ? "" : jdbcUrl.trim();
        if (url.isEmpty()) {
            throw new BizException(400, "数据库连接串不能为空");
        }
        try {
            dialect.validateJdbcUrl(url);
        } catch (IllegalArgumentException e) {
            throw new BizException(400, e.getMessage());
        }
        String user = username == null ? "" : username.trim();
        if (user.isEmpty()) {
            throw new BizException(400, "数据库用户名不能为空");
        }
        String pwd = password;
        if (pwd == null || pwd.isEmpty()) {
            EffectiveDatabaseSettings current = load().settings();
            pwd = current.password() == null ? "" : current.password();
        }
        return new EffectiveDatabaseSettings(type.getType(), url, user, pwd,
                type.getDriverClassName(), "request");
    }

    /** 持久化配置（口令加密），供后续启动与业务请求使用 */
    public void save(EffectiveDatabaseSettings settings) {
        SetupDatabaseDialect dialect = dialectRegistry.require(settings.type());
        dialect.validateJdbcUrl(settings.jdbcUrl());
        StoredDatabaseConfig stored = new StoredDatabaseConfig(
                settings.type(),
                settings.jdbcUrl(),
                settings.username(),
                encryptionService.encrypt(settings.password() == null ? "" : settings.password()),
                settings.driverClassName(),
                Instant.now().toString());
        try {
            Files.createDirectories(setupDir);
            String json = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(stored);
            Path temp = Files.createTempFile(setupDir, "database-", ".json.tmp");
            try {
                Files.writeString(temp, json, StandardCharsets.UTF_8);
                applyOwnerOnlyPermissions(temp);
                try {
                    Files.move(temp, configFile, StandardCopyOption.REPLACE_EXISTING,
                            StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, configFile, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        } catch (IOException e) {
            throw new BizException(500, "保存数据库配置失败: " + e.getMessage());
        }
        log.info("数据库配置已保存: type={}, url={}, username={}",
                settings.type(), settings.jdbcUrl(), settings.username());
    }

    private String inferType(String jdbcUrl, String driverClass) {
        String url = jdbcUrl == null ? "" : jdbcUrl.trim().toLowerCase(Locale.ROOT);
        if (url.startsWith("jdbc:postgresql:")) {
            return SetupDatabaseType.POSTGRESQL.getType();
        }
        if (url.startsWith("jdbc:mysql:")) {
            return SetupDatabaseType.MYSQL.getType();
        }
        if (url.startsWith("jdbc:oracle:")) {
            return SetupDatabaseType.ORACLE.getType();
        }
        if (url.startsWith("jdbc:sqlserver:")) {
            return SetupDatabaseType.SQLSERVER.getType();
        }
        String driver = driverClass == null ? "" : driverClass.toLowerCase(Locale.ROOT);
        if (driver.contains("mysql")) {
            return SetupDatabaseType.MYSQL.getType();
        }
        if (driver.contains("oracle")) {
            return SetupDatabaseType.ORACLE.getType();
        }
        if (driver.contains("sqlserver")) {
            return SetupDatabaseType.SQLSERVER.getType();
        }
        return SetupDatabaseType.POSTGRESQL.getType();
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

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    /** 当前生效的主库配置（含明文口令，仅限服务端内部使用） */
    public record EffectiveDatabaseSettings(
            String type,
            String jdbcUrl,
            String username,
            String password,
            String driverClassName,
            String source) {

        public boolean passwordConfigured() {
            return password != null && !password.isEmpty();
        }
    }

    public record LoadResult(EffectiveDatabaseSettings settings, String error) {
    }

    public record StoredDatabaseConfig(
            String type,
            String jdbcUrl,
            String username,
            String passwordEncrypted,
            String driverClassName,
            String configuredAt) {
    }
}
