package com.hungersmplink.common;

import com.hungersmplink.common.api.PlayerState;
import com.hungersmplink.common.message.LinkMessage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigAndStorageTest {

    private static final String TOKEN = "hnmc_0123456789abcdefghijABCDEFGHIJ-_";

    @TempDir
    Path folder;

    private Config load(String yaml) throws IOException {
        Files.writeString(folder.resolve("config.yaml"), yaml);
        return Config.load(folder);
    }

    @Test
    void theTemplateIsTheDefaults() throws IOException {
        assertEquals(Config.defaults(), Config.load(folder.resolve("new")));
        assertTrue(Files.readString(folder.resolve("new/config.yaml")).contains("smplink setup"));
        assertEquals(Config.defaults(), load(""));
    }

    @Test
    void readsAndLimitsValues() throws IOException {
        Config config = load("api-url: https://api.example.com/api/v1/\nreport-seconds: 5\nstatistics: false\nannounce-milestones: false\ndebug: true\n");
        assertEquals("https://api.example.com/api/v1", config.apiUrl().toString());
        assertEquals(30, config.reportSeconds());
        assertFalse(config.statistics());
        assertFalse(config.announceMilestones());
        assertTrue(load("statistics: true").announceMilestones());
        assertTrue(config.debug());
        assertEquals(120, load("report-seconds: 9000").reportSeconds());
    }

    @Test
    void linkReminders() throws IOException {
        Config config = load("link-reminder-message: \"Hi\\nthere\"\nlink-reminder-minutes: 5\n");
        assertEquals("Hi\nthere", config.linkReminderMessage());
        assertEquals(5, config.linkReminderMinutes());
        assertEquals(Config.DEFAULT_LINK_REMINDER, load("debug: true").linkReminderMessage()); // an older file
        assertEquals("", load("link-reminder-message: \"\"").linkReminderMessage());
        assertEquals("", load("link-reminder-message:").linkReminderMessage());
        assertEquals(0, load("link-reminder-minutes: -1").linkReminderMinutes());
        assertEquals(1440, load("link-reminder-minutes: 9000").linkReminderMinutes());
        assertTrue(assertThrows(IOException.class, () -> load("link-reminder-minutes: often")).getMessage().contains("link-reminder-minutes"));
    }

    @Test
    void theTokenOnlyTravelsEncrypted() throws IOException {
        for (String local : List.of("http://localhost:8000/api/v1", "http://127.0.0.1:8000", "http://[::1]:8000")) {
            assertEquals(local, load("api-url: \"" + local + "\"").apiUrl().toString());
        }
        for (String bad : List.of("http://api.hungernet.dev/api/v1", "ftp://x", "api.hungernet.dev", "https://", "http://localhost.evil.com",
                "https://user:pw@api.hungernet.dev", "not a url", "https://x/?a=b")) {
            assertThrows(IOException.class, () -> load("api-url: \"" + bad + "\""), bad);
        }
    }

    @Test
    void brokenFilesAreExplained() {
        for (String bad : List.of("a: [", "- a\n- b", "report-seconds: soon", "!!java.net.URL [\"http://x\"]")) {
            IOException error = assertThrows(IOException.class, () -> load(bad), bad);
            assertFalse(error.getMessage().contains("\n"), error.getMessage());
        }
    }

    @Test
    void theTokenIsKeptPrivate() throws IOException {
        Storage storage = new Storage(folder);
        assertNull(storage.token());
        storage.saveToken(TOKEN);
        assertEquals(TOKEN, storage.token());
        if (FileSystems.getDefault().supportedFileAttributeViews().contains("posix")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(folder.resolve("storage/token"))));
            assertEquals("rwx------", PosixFilePermissions.toString(Files.getPosixFilePermissions(folder.resolve("storage"))));
        }
        try (var files = Files.list(folder.resolve("storage"))) {
            assertEquals(1, files.count()); // no temporary files left
        }
        Files.writeString(folder.resolve("storage/token"), "garbage");
        assertNull(storage.token());
        storage.deleteToken();
        storage.deleteToken();
    }

    /** The text after the mod's name: colour, styles and what a click does, per piece. */
    private static String pieces(String text) {
        return LinkMessage.reminder(text, true).segments().stream().skip(2).map(piece -> {
            LinkMessage.Style style = piece.style();
            return "[" + (style.rgb() == null ? "" : String.format("%06x ", style.rgb())) + (style.bold() ? "bold " : "")
                    + (style.italic() ? "italic " : "") + (piece.url() != null ? "opens " + piece.url() + " " : "")
                    + (piece.command() != null ? "runs " + piece.command() + " " : "") + piece.text() + "]";
        }).collect(java.util.stream.Collectors.joining());
    }

    @Test
    void remindersCanBeFormatted() {
        assertEquals("[Type ][runs /link /link][ now]", pieces("Type /link now"));
        assertEquals("[55ff55 a][55ff55 bold b][ff8800 c][italic d][e]", pieces("&aa&lb&#FF8800c&r&od&re"));
        assertEquals("[55ff55 bold runs /link /link][.]", pieces("&a&l/link&r."));
        assertEquals("[runs /link hide /link hide][ ][runs /link /link][ showing]", pieces("/link hide /link showing"));
        assertEquals("[you & me, Q&A, &z &#12 &]", pieces("you & me, Q&A, &z &#12 &"));
        assertEquals("[/linked x/link /link/x]", pieces("/linked x/link /link/x"));
        assertEquals("[opens https://x.gg/link https://x.gg/link][, ok]", pieces("https://x.gg/link, ok"));
        assertEquals("[ff5555 opens https://x.gg/?a=1&b=2 https://x.gg/?a=1&b=2][ff5555 !]", pieces("&chttps://x.gg/?a=1&b=2!"));
        assertEquals("[opens https://x.gg https://x.gg][ff5555 z]", pieces("https://x.gg&cz"));
        assertEquals("[https://x.gg/{a} https://]", pieces("https://x.gg/{a} https://"));
        assertEquals("Hunger SMP Link » Hi", LinkMessage.reminder("&aHi", true).plain());
        assertEquals("    Hi", LinkMessage.reminder("&aHi", false).plain());
    }

    @Test
    void messagesReadWithoutColours() {
        assertEquals("Hunger SMP Link » Status", LinkMessage.header("Status").plain());
        assertEquals("  • Your code  BCDF-2345", LinkMessage.detail("Your code", "BCDF-2345").plain());
        assertEquals("  › /unlink  undo the link", LinkMessage.usage("/unlink", "undo the link").plain());
        assertEquals("https://hungernet.dev", LinkMessage.link("x", "https://hungernet.dev").segments().getLast().url());
        assertNull(LinkMessage.link("x", "javascript:alert(1)").segments().getLast().url());
        assertEquals("  ★ Steve reached 100 deaths", LinkMessage.milestone("Steve", "100 deaths", null).plain());
        assertNull(LinkMessage.milestone("Steve", "100 deaths", "javascript:alert(1)").segments().getLast().url());
        assertEquals("@alex", new PlayerState(false, "alex", "Alex").account());
        assertEquals("Alex P (@alex)", new PlayerState(false, "alex", "Alex P").account());
    }
}
