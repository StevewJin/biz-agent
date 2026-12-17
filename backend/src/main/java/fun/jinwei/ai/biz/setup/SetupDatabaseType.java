package fun.jinwei.ai.biz.setup;

import java.util.Locale;

/**
 * 平台主库候选类型。
 *
 * <p>当前仅 PostgreSQL 有对应的 {@link SetupDatabaseDialect} 实现；其余类型先作为
 * “即将支持”项展示，后续实现对应方言并注册即可接入安装向导。</p>
 */
public enum SetupDatabaseType {
    POSTGRESQL("postgresql", "PostgreSQL", 5432,
            "org.postgresql.Driver", "jdbc:postgresql://localhost:5432/bizagent"),
    MYSQL("mysql", "MySQL", 3306,
            "com.mysql.cj.jdbc.Driver", "jdbc:mysql://localhost:3306/bizagent"),
    ORACLE("oracle", "Oracle", 1521,
            "oracle.jdbc.OracleDriver", "jdbc:oracle:thin:@//localhost:1521/ORCLPDB1"),
    SQLSERVER("sqlserver", "SQL Server", 1433,
            "com.microsoft.sqlserver.jdbc.SQLServerDriver", "jdbc:sqlserver://localhost:1433;databaseName=bizagent");

    private final String type;
    private final String label;
    private final int defaultPort;
    private final String driverClassName;
    private final String jdbcUrlExample;

    SetupDatabaseType(String type, String label, int defaultPort,
                      String driverClassName, String jdbcUrlExample) {
        this.type = type;
        this.label = label;
        this.defaultPort = defaultPort;
        this.driverClassName = driverClassName;
        this.jdbcUrlExample = jdbcUrlExample;
    }

    public String getType() {
        return type;
    }

    public String getLabel() {
        return label;
    }

    public int getDefaultPort() {
        return defaultPort;
    }

    public String getDriverClassName() {
        return driverClassName;
    }

    public String getJdbcUrlExample() {
        return jdbcUrlExample;
    }

    public static SetupDatabaseType fromType(String type) {
        if (type == null) {
            return null;
        }
        String normalized = type.trim().toLowerCase(Locale.ROOT);
        for (SetupDatabaseType value : values()) {
            if (value.type.equals(normalized)) {
                return value;
            }
        }
        return null;
    }
}
