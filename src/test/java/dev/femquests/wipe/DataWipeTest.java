package dev.femquests.wipe;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The same test is in every Fem plugin that carries DataWipe (only the package differs). */
class DataWipeTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 21, 19, 30, 5);
    private static final Logger LOG = Logger.getAnonymousLogger();

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text);
    }

    private static void arm(Path data) throws IOException {
        new DataWipe.State(false, "", "", "", "").arm(NOW, "Leeroy").write(data.resolve(DataWipe.STATE_FILE));
    }

    @Test
    void notArmedDoesNothing(@TempDir Path data) throws IOException {
        write(data.resolve("data.mv.db"), "db");
        assertFalse(DataWipe.atStartup("Test", data, DataWipe.h2(data, "data"), NOW, LOG));
        assertTrue(Files.exists(data.resolve("data.mv.db")));
    }

    @Test
    void armedMovesTheH2FilesOnceAndKeepsEverythingElse(@TempDir Path data) throws IOException {
        write(data.resolve("data.mv.db"), "db");
        write(data.resolve("data.trace.db"), "trace");
        write(data.resolve("other.mv.db"), "someone else's");
        write(data.resolve("config.yml"), "x: 1");
        arm(data);

        assertTrue(DataWipe.atStartup("Test", data, DataWipe.h2(data, "data"), NOW, LOG));
        Path backup = data.resolve("wipe-backups/2026-12-21_19-30-05");
        assertEquals("db", Files.readString(backup.resolve("data.mv.db")));
        assertTrue(Files.exists(backup.resolve("data.trace.db")));
        assertFalse(Files.exists(data.resolve("data.mv.db")));
        assertTrue(Files.exists(data.resolve("other.mv.db")), "only the plugin's own database file");
        assertTrue(Files.exists(data.resolve("config.yml")));

        DataWipe.State after = DataWipe.State.read(data.resolve(DataWipe.STATE_FILE));
        assertFalse(after.armed(), "runs once");
        assertTrue(after.lastResult().startsWith("OK"), after.lastResult());
        write(data.resolve("data.mv.db"), "new season");
        assertFalse(DataWipe.atStartup("Test", data, DataWipe.h2(data, "data"), NOW.plusMinutes(5), LOG));
        assertEquals("new season", Files.readString(data.resolve("data.mv.db")));
    }

    @Test
    void aFailingWipeChangesNothingAndStaysArmed(@TempDir Path data) throws IOException {
        arm(data);
        DataWipe.Wiper broken = DataWipe.mysql("s_test", "test_", () -> {
            throw new java.sql.SQLException("Communications link failure");
        });
        assertFalse(DataWipe.atStartup("Test", data, broken, NOW, LOG));
        DataWipe.State after = DataWipe.State.read(data.resolve(DataWipe.STATE_FILE));
        assertTrue(after.armed());
        assertTrue(after.lastResult().contains("Communications link failure"), after.lastResult());
    }

    @Test
    void anEmptyPrefixIsRefused(@TempDir Path data) {
        DataWipe.Wiper noPrefix = DataWipe.mysql("s_test", "", () -> {
            throw new AssertionError("must not even connect");
        });
        try {
            noPrefix.preview();
            throw new AssertionError("expected a refusal");
        } catch (Exception e) {
            assertTrue(e.getMessage().contains("no table prefix"), e.getMessage());
        }
    }

    @Test
    void cancelDisarms(@TempDir Path data) throws IOException {
        arm(data);
        Path state = data.resolve(DataWipe.STATE_FILE);
        DataWipe.State.read(state).disarm().write(state);
        assertFalse(DataWipe.State.read(state).armed());
    }
}
