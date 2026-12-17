package fun.jinwei.ai.biz.setup;

import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 版本化 SQL 迁移脚本发现与执行。
 *
 * <p>脚本命名：{@code V<版本号>__<描述>.sql}，例如 {@code V2__baseline.sql}。
 * 应用启动不会自动改表；只有安装向导（首次安装 / 升级）在单个数据库事务中执行脚本。</p>
 */
@Slf4j
@Component
public class SchemaMigrationRunner {

    private static final Pattern SCRIPT_NAME = Pattern.compile("^V(\\d+)__(.+)\\.sql$");

    private final PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();
    private final Map<String, List<MigrationScript>> cache = new ConcurrentHashMap<>();

    public record MigrationScript(int version, String description, Resource resource) {
    }

    public List<MigrationScript> scripts(SetupDatabaseDialect dialect) {
        return cache.computeIfAbsent(dialect.type(), ignored -> discover(dialect));
    }

    private List<MigrationScript> discover(SetupDatabaseDialect dialect) {
        List<MigrationScript> scripts = new ArrayList<>();
        try {
            Resource[] resources = resolver.getResources(dialect.migrationLocation());
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename == null) {
                    continue;
                }
                Matcher matcher = SCRIPT_NAME.matcher(filename);
                if (!matcher.matches()) {
                    continue;
                }
                int version = Integer.parseInt(matcher.group(1));
                String description = matcher.group(2).replace('_', ' ');
                scripts.add(new MigrationScript(version, description, resource));
            }
        } catch (IOException e) {
            throw new IllegalStateException("扫描数据库迁移脚本失败: " + e.getMessage(), e);
        }
        scripts.sort(Comparator.comparingInt(MigrationScript::version));
        for (int i = 1; i < scripts.size(); i++) {
            if (scripts.get(i).version() == scripts.get(i - 1).version()) {
                throw new IllegalStateException("数据库迁移脚本版本重复: V" + scripts.get(i).version());
            }
        }
        return List.copyOf(scripts);
    }

    /** 当前应用内置的最高 schema 版本 */
    public int currentVersion(SetupDatabaseDialect dialect) {
        return scripts(dialect).stream()
                .mapToInt(MigrationScript::version)
                .max()
                .orElse(0);
    }

    /** 需要执行的脚本（版本号大于已安装版本） */
    public List<MigrationScript> pending(SetupDatabaseDialect dialect, int installedVersion) {
        return scripts(dialect).stream()
                .filter(script -> script.version() > installedVersion)
                .toList();
    }

    public List<MigrationInfo> toInfos(List<MigrationScript> scripts) {
        return scripts.stream()
                .map(script -> MigrationInfo.builder()
                        .version(script.version())
                        .description(script.description())
                        .build())
                .toList();
    }

    /** 在调用方提供的事务连接中顺序执行脚本，并在每个脚本后写入 schema_version */
    public List<MigrationScript> apply(Connection connection, SetupDatabaseDialect dialect,
                                       String schema, List<MigrationScript> scripts) throws SQLException {
        List<MigrationScript> applied = new ArrayList<>();
        for (MigrationScript script : scripts) {
            log.info("执行数据库迁移脚本: V{}__{}", script.version(), script.description());
            EncodedResource encoded = new EncodedResource(script.resource(), StandardCharsets.UTF_8);
            ScriptUtils.executeSqlScript(connection, encoded, false, false,
                    ScriptUtils.DEFAULT_COMMENT_PREFIX,
                    ScriptUtils.DEFAULT_STATEMENT_SEPARATOR,
                    ScriptUtils.DEFAULT_BLOCK_COMMENT_START_DELIMITER,
                    ScriptUtils.DEFAULT_BLOCK_COMMENT_END_DELIMITER);
            dialect.writeMeta(connection, schema, "schema_version", String.valueOf(script.version()));
            applied.add(script);
        }
        return applied;
    }
}
