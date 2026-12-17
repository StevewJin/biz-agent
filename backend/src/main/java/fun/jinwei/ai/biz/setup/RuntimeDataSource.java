package fun.jinwei.ai.biz.setup;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.io.PrintWriter;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.SQLFeatureNotSupportedException;
import java.util.logging.Logger;

/**
 * 运行期主库连接池。
 *
 * <p>与 Spring Boot 默认数据源不同：连接参数来自 {@link DatabaseSettingsService}，
 * 因此安装向导保存新配置后可以在不重启的情况下切换到新数据库。连接池延迟创建
 * （{@code initializationFailTimeout = -1}），数据库尚未就绪时应用仍可启动并展示安装引导页。</p>
 */
@Slf4j
@Component
public class RuntimeDataSource implements DataSource, DisposableBean {

    private final DatabaseSettingsService settingsService;
    private final int maxPoolSize;
    private final long connectionTimeoutMs;

    private volatile HikariDataSource pool;

    public RuntimeDataSource(
            DatabaseSettingsService settingsService,
            @Value("${spring.datasource.hikari.maximum-pool-size:10}") int maxPoolSize,
            @Value("${spring.datasource.hikari.connection-timeout:10000}") long connectionTimeoutMs) {
        this.settingsService = settingsService;
        this.maxPoolSize = maxPoolSize;
        this.connectionTimeoutMs = connectionTimeoutMs;
    }

    /** 配置变更（安装向导保存连接串）后调用：关闭旧连接池，下次取连接时按新配置重建 */
    public synchronized void reload() {
        HikariDataSource current = pool;
        pool = null;
        if (current != null) {
            try {
                current.close();
            } catch (Exception e) {
                log.warn("关闭旧数据库连接池失败: {}", e.getMessage());
            }
        }
    }

    private HikariDataSource currentPool() throws SQLException {
        HikariDataSource existing = pool;
        if (existing != null && !existing.isClosed()) {
            return existing;
        }
        synchronized (this) {
            existing = pool;
            if (existing != null && !existing.isClosed()) {
                return existing;
            }
            try {
                HikariDataSource created = createPool();
                pool = created;
                return created;
            } catch (RuntimeException e) {
                throw new SQLException("无法初始化平台数据库连接池: "
                        + SetupUtils.rootMessage(e), e);
            }
        }
    }

    private HikariDataSource createPool() {
        DatabaseSettingsService.LoadResult loaded = settingsService.load();
        DatabaseSettingsService.EffectiveDatabaseSettings settings = loaded.settings();
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(settings.jdbcUrl());
        config.setUsername(settings.username());
        config.setPassword(settings.password() == null ? "" : settings.password());
        if (settings.driverClassName() != null && !settings.driverClassName().isBlank()) {
            config.setDriverClassName(settings.driverClassName());
        }
        config.setMaximumPoolSize(maxPoolSize);
        // 延迟建连：数据库不可用时应用仍可启动并展示安装 / 升级向导
        config.setMinimumIdle(0);
        config.setConnectionTimeout(connectionTimeoutMs);
        config.setIdleTimeout(300000);
        config.setInitializationFailTimeout(-1);
        config.setPoolName("bizagent-main");
        config.setRegisterMbeans(false);
        log.info("初始化平台数据库连接池: type={}, url={}, source={}",
                settings.type(), settings.jdbcUrl(), settings.source());
        return new HikariDataSource(config);
    }

    @Override
    public Connection getConnection() throws SQLException {
        try {
            return currentPool().getConnection();
        } catch (RuntimeException e) {
            throw new SQLException("无法连接平台数据库: " + SetupUtils.rootMessage(e), e);
        }
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        try {
            return currentPool().getConnection(username, password);
        } catch (RuntimeException e) {
            throw new SQLException("无法连接平台数据库: " + SetupUtils.rootMessage(e), e);
        }
    }

    @Override
    public PrintWriter getLogWriter() throws SQLException {
        return currentPool().getLogWriter();
    }

    @Override
    public void setLogWriter(PrintWriter out) throws SQLException {
        currentPool().setLogWriter(out);
    }

    @Override
    public void setLoginTimeout(int seconds) throws SQLException {
        currentPool().setLoginTimeout(seconds);
    }

    @Override
    public int getLoginTimeout() throws SQLException {
        return currentPool().getLoginTimeout();
    }

    @Override
    public Logger getParentLogger() throws SQLFeatureNotSupportedException {
        try {
            return currentPool().getParentLogger();
        } catch (SQLException e) {
            throw new SQLFeatureNotSupportedException(e);
        }
    }

    @Override
    public <T> T unwrap(Class<T> iface) throws SQLException {
        return currentPool().unwrap(iface);
    }

    @Override
    public boolean isWrapperFor(Class<?> iface) throws SQLException {
        return currentPool().isWrapperFor(iface);
    }

    @Override
    public void destroy() {
        reload();
    }
}
