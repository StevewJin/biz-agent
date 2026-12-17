package fun.jinwei.ai.biz.setup;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 安装向导可选的数据库类型（供前端渲染选择器）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class DatabaseTypeOption {
    private String type;
    private String label;
    private int defaultPort;
    private boolean supported;
    private String driverClassName;
    private String jdbcUrlExample;
}
