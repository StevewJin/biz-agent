package fun.jinwei.ai.biz.setup;

import fun.jinwei.ai.biz.exception.BizException;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 主库方言注册表：把可用实现与向导展示的数据库类型清单关联起来。
 */
@Component
public class DatabaseDialectRegistry {

    private final Map<String, SetupDatabaseDialect> dialects;

    public DatabaseDialectRegistry(List<SetupDatabaseDialect> implementations) {
        Map<String, SetupDatabaseDialect> map = new LinkedHashMap<>();
        for (SetupDatabaseDialect dialect : implementations) {
            map.put(dialect.type(), dialect);
        }
        this.dialects = Map.copyOf(map);
    }

    /** 返回已实现的方言；未实现时返回 null */
    public SetupDatabaseDialect find(String type) {
        if (type == null) {
            return null;
        }
        return dialects.get(type.trim().toLowerCase(Locale.ROOT));
    }

    /** 要求该数据库类型当前已支持，否则抛出 400 */
    public SetupDatabaseDialect require(String type) {
        SetupDatabaseType known = SetupDatabaseType.fromType(type);
        if (known == null) {
            throw new BizException(400, "不支持的数据库类型: " + type);
        }
        SetupDatabaseDialect dialect = find(known.getType());
        if (dialect == null) {
            throw new BizException(400, known.getLabel() + " 暂未支持，将在后续版本开放");
        }
        return dialect;
    }

    public String defaultType() {
        return SetupDatabaseType.POSTGRESQL.getType();
    }

    public List<DatabaseTypeOption> options() {
        List<DatabaseTypeOption> options = new ArrayList<>();
        for (SetupDatabaseType type : SetupDatabaseType.values()) {
            options.add(DatabaseTypeOption.builder()
                    .type(type.getType())
                    .label(type.getLabel())
                    .defaultPort(type.getDefaultPort())
                    .supported(dialects.containsKey(type.getType()))
                    .driverClassName(type.getDriverClassName())
                    .jdbcUrlExample(type.getJdbcUrlExample())
                    .build());
        }
        return options;
    }
}
