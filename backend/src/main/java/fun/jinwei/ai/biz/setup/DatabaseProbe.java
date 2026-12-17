package fun.jinwei.ai.biz.setup;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.Statement;

/**
 * 使用短超时的临时连接池探测目标数据库，避免状态检查阻塞业务请求。
 */
@Slf4j
@Component
public class DatabaseProbe {

    @FunctionalInterface
    public interface SqlWork<T> {
        T apply(Connection connection) throws Exception;
    }

    public <T> T withConnection(DatabaseSettingsService.EffectiveDatabaseSettings settings,
                                int timeoutMs, SqlWork<T> work) throws Exception {
        if (settings == null) {
            throw new IllegalArgumentException("缺少数据库连接配置");
        }
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(settings.jdbcUrl());
        config.setUsername(settings.username());
        config.setPassword(settings.password() == null ? "" : settings.password());
        if (settings.driverClassName() != null && !settings.driverClassName().isBlank()) {
            config.setDriverClassName(settings.driverClassName());
        }
        config.setMaximumPoolSize(1);
        config.setMinimumIdle(0);
        config.setConnectionTimeout(timeoutMs);
        config.setValidationTimeout(Math.max(250, Math.min(timeoutMs, 2000)));
        config.setInitializationFailTimeout(-1);
        config.setPoolName("bizagent-setup-probe");
        config.setRegisterMbeans(false);
        try (HikariDataSource dataSource = new HikariDataSource(config);
             Connection connection = dataSource.getConnection()) {
            return work.apply(connection);
        }
    }

    public SetupDatabaseTestResult test(DatabaseSettingsService.EffectiveDatabaseSettings settings) {
        try {
            return withConnection(settings, 3000, connection -> {
                if (!connection.isValid(2)) {
                    return SetupDatabaseTestResult.builder()
                            .ok(false).message("数据库连接无效").build();
                }
                try (Statement statement = connection.createStatement();
                     ResultSet ignored = statement.executeQuery("SELECT 1")) {
                    // 能执行查询即视为可用
                }
                DatabaseMetaData metaData = connection.getMetaData();
                String product = metaData.getDatabaseProductName();
                String version = metaData.getDatabaseProductVersion();
                return SetupDatabaseTestResult.builder()
                        .ok(true)
                        .message("连接成功：" + product + " " + version)
                        .productName(product)
                        .productVersion(version)
                        .build();
            });
        } catch (Exception e) {
            String message = SetupUtils.rootMessage(e);
            log.warn("安装向导数据库连接测试失败: {}", message);
            return SetupDatabaseTestResult.builder()
                    .ok(false)
                    .message("连接失败: " + message)
                    .build();
        }
    }
}
