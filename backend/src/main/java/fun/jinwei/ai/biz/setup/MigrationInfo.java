package fun.jinwei.ai.biz.setup;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 待执行 / 已执行的数据库迁移脚本摘要。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MigrationInfo {
    private int version;
    private String description;
}
