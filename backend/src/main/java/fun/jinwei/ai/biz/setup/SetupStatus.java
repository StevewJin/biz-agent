package fun.jinwei.ai.biz.setup;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * 安装 / 升级向导状态。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class SetupStatus {
    private SetupPhase phase;
    private String appVersion;
    private int currentSchemaVersion;
    private Integer installedSchemaVersion;
    private boolean databaseReachable;
    private boolean schemaInitialized;
    private String message;
    private DatabaseInfo database;
    @Builder.Default
    private List<DatabaseTypeOption> databaseTypes = new ArrayList<>();
    @Builder.Default
    private List<MigrationInfo> pendingMigrations = new ArrayList<>();
}
