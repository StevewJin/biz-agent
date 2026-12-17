package fun.jinwei.ai.biz.setup;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 数据库连接测试结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SetupDatabaseTestResult {
    private boolean ok;
    private String message;
    private String productName;
    private String productVersion;
}
