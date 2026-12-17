package fun.jinwei.ai.biz.setup;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchemaMigrationRunnerTest {

    @Test
    void discoversVersionedScriptsInAscendingOrder() {
        SchemaMigrationRunner runner = new SchemaMigrationRunner();
        PostgresSetupDialect dialect = new PostgresSetupDialect();

        List<SchemaMigrationRunner.MigrationScript> scripts = runner.scripts(dialect);
        assertFalse(scripts.isEmpty());
        for (int i = 1; i < scripts.size(); i++) {
            assertTrue(scripts.get(i - 1).version() < scripts.get(i).version());
        }
        assertEquals(0, runner.pending(dialect, runner.currentVersion(dialect)).size());
        assertTrue(runner.pending(dialect, 1).stream()
                .anyMatch(script -> script.version() == 2 && "baseline".equals(script.description())));
    }
}
