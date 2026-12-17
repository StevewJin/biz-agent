package fun.jinwei.ai.biz.setup;

import org.springframework.stereotype.Component;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * PostgreSQL 主库方言实现。
 */
@Component
public class PostgresSetupDialect implements SetupDatabaseDialect {

    @Override
    public String type() {
        return SetupDatabaseType.POSTGRESQL.getType();
    }

    @Override
    public String migrationLocation() {
        return "classpath*:db/postgresql/V*.sql";
    }

    @Override
    public void validateJdbcUrl(String jdbcUrl) {
        if (jdbcUrl == null || !jdbcUrl.trim().startsWith("jdbc:postgresql:")) {
            throw new IllegalArgumentException("PostgreSQL 连接串应以 jdbc:postgresql: 开头");
        }
    }

    @Override
    public boolean schemaExists(Connection connection, String schema) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM pg_namespace WHERE nspname = ?")) {
            ps.setString(1, schema);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    @Override
    public boolean coreTablesExist(Connection connection, String schema) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM information_schema.tables " +
                        "WHERE table_schema = ? AND table_name = 'ba_users' LIMIT 1")) {
            ps.setString(1, schema);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    @Override
    public String readSchemaVersion(Connection connection, String schema) throws SQLException {
        if (!tableExists(connection, schema, "ba_system_meta")) {
            return null;
        }
        String sql = "SELECT meta_value FROM " + qualified(schema, "ba_system_meta")
                + " WHERE meta_key = 'schema_version'";
        try (PreparedStatement ps = connection.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getString(1) : null;
        }
    }

    @Override
    public void writeMeta(Connection connection, String schema, String key, String value) throws SQLException {
        String sql = "INSERT INTO " + qualified(schema, "ba_system_meta")
                + " (meta_key, meta_value) VALUES (?, ?) "
                + "ON CONFLICT (meta_key) DO UPDATE "
                + "SET meta_value = EXCLUDED.meta_value, updated_at = CURRENT_TIMESTAMP";
        try (PreparedStatement ps = connection.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    private boolean tableExists(Connection connection, String schema, String table) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM information_schema.tables " +
                        "WHERE table_schema = ? AND table_name = ? LIMIT 1")) {
            ps.setString(1, schema);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private String qualified(String schema, String table) {
        return SetupUtils.quoteIdentifier(schema) + "." + SetupUtils.quoteIdentifier(table);
    }
}
