package fun.jinwei.ai.biz.setup;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 当前生效的主库配置（不包含明文口令）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DatabaseInfo {
    private String type;
    private String label;
    private String jdbcUrl;
    private String username;
    private String schema;
    /** config-file / environment */
    private String source;
    private boolean passwordConfigured;
    private String driverClassName;
}
