package fun.jinwei.ai.biz.setup;

import java.sql.Connection;
import java.sql.SQLException;

/**
 * 主库方言适配接口。
 *
 * <p>安装向导与升级流程只通过该接口探测 schema、读取 / 写入版本元数据并定位迁移脚本，
 * 新增数据库类型时实现该接口并注册为 Spring Bean 即可。</p>
 */
public interface SetupDatabaseDialect {

    /** 对应 {@link SetupDatabaseType#getType()} */
    String type();

    /** 迁移脚本资源匹配模式，例如 {@code classpath*:db/postgresql/V*.sql} */
    String migrationLocation();

    /** 校验连接串格式，不合法时抛出 IllegalArgumentException */
    void validateJdbcUrl(String jdbcUrl);

    /** 目标 schema 是否存在 */
    boolean schemaExists(Connection connection, String schema) throws SQLException;

    /** 平台核心表（至少包含用户表）是否存在 */
    boolean coreTablesExist(Connection connection, String schema) throws SQLException;

    /**
     * 读取 schema_version 元数据；没有元数据表或没有该键时返回 null。
     */
    String readSchemaVersion(Connection connection, String schema) throws SQLException;

    /** 写入 / 更新一条系统元数据 */
    void writeMeta(Connection connection, String schema, String key, String value) throws SQLException;
}
