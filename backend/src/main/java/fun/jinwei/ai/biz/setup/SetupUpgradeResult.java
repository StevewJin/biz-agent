package fun.jinwei.ai.biz.setup;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 数据库升级结果。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SetupUpgradeResult {
    private int schemaVersion;
    private String appVersion;
    @Builder.Default
    private List<MigrationInfo> appliedMigrations = new ArrayList<>();
}
