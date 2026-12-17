package fun.jinwei.ai.biz.setup;

import com.fasterxml.jackson.databind.ObjectMapper;
import fun.jinwei.ai.biz.exception.BizException;
import fun.jinwei.ai.biz.service.encryption.EncryptionService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DatabaseSettingsServiceTest {

    @TempDir
    Path tempDir;

    private DatabaseSettingsService service() {
        String key = Base64.getEncoder().encodeToString(new byte[32]);
        EncryptionService encryption = new EncryptionService(key, tempDir.resolve("data").toString());
        DatabaseDialectRegistry registry = new DatabaseDialectRegistry(List.of(new PostgresSetupDialect()));
        return new DatabaseSettingsService(
                new ObjectMapper(),
                encryption,
                registry,
                tempDir.resolve("setup").toString(),
                "bi",
                "jdbc:postgresql://localhost:5432/bizagent",
                "bizagent",
                "env-secret",
                "org.postgresql.Driver");
    }

    @Test
    void fallsBackToEnvironmentAndKeepsPasswordWhenBlank() {
        DatabaseSettingsService service = service();

        DatabaseSettingsService.LoadResult loaded = service.load();
        assertNull(loaded.error());
        assertEquals("environment", loaded.settings().source());
        assertEquals("env-secret", loaded.settings().password());

        DatabaseSettingsService.EffectiveDatabaseSettings resolved = service.resolve(
                "postgresql", "jdbc:postgresql://db.example:5432/biz", "admin", "");
        assertEquals("env-secret", resolved.password());
        assertEquals("postgresql", resolved.type());
    }

    @Test
    void savedPasswordIsEncryptedAndConfigFileTakesPrecedence() throws Exception {
        DatabaseSettingsService service = service();
        DatabaseSettingsService.EffectiveDatabaseSettings settings = service.resolve(
                "postgresql", "jdbc:postgresql://db.example:5432/biz", "admin", "s3cr3t-pass");

        service.save(settings);

        assertTrue(service.configFileExists());
        Path file = service.getSetupDir().resolve("database.json");
        String json = Files.readString(file, StandardCharsets.UTF_8);
        assertFalse(json.contains("s3cr3t-pass"));
        assertTrue(json.contains("passwordEncrypted"));

        DatabaseSettingsService.LoadResult loaded = service.load();
        assertNull(loaded.error());
        assertEquals("config-file", loaded.settings().source());
        assertEquals("jdbc:postgresql://db.example:5432/biz", loaded.settings().jdbcUrl());
        assertEquals("s3cr3t-pass", loaded.settings().password());
        assertEquals("postgresql", loaded.settings().type());
    }

    @Test
    void rejectsUnsupportedDatabaseType() {
        DatabaseSettingsService service = service();
        BizException error = assertThrows(BizException.class, () -> service.resolve(
                "mysql", "jdbc:mysql://localhost:3306/biz", "root", "pass"));
        assertTrue(error.getMessage().contains("MySQL"));
    }

    @Test
    void rejectsWrongJdbcUrlForDialect() {
        DatabaseSettingsService service = service();
        assertThrows(BizException.class, () -> service.resolve(
                "postgresql", "jdbc:mysql://localhost:3306/biz", "root", "pass"));
    }
}
