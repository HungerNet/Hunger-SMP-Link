package com.hungersmplink.common.api;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Everyone on the server sees what comes out of here. */
class MilestoneTest {

    private static final String STEVE = "11111111-1111-4111-8111-111111111111";

    private static List<Milestone> read(String json) {
        return Milestone.read(JsonParser.parseString(json));
    }

    @Test
    void readsWhatTheApiSends() {
        assertEquals(List.of(new Milestone(UUID.fromString(STEVE), "1,000 mob kills", "https://hungersmp.com/players/Steve"),
                        new Milestone(UUID.fromString(STEVE), "100 km travelled", null)),
                read("[{\"uuid\": \"" + STEVE + "\", \"name\": \"Steve\", \"title\": \"1,000 mob kills\", \"url\": \"https://hungersmp.com/players/Steve\"},"
                        + "{\"uuid\": \"" + STEVE + "\", \"name\": \"Steve\", \"title\": \"100 km travelled\", \"url\": null}]"));
    }

    @Test
    void leavesOutWhatIsNotAMilestone() {
        assertEquals(List.of(), Milestone.read(null));
        for (String odd : List.of("null", "7", "\"text\"", "{}", "{\"uuid\": \"" + STEVE + "\", \"title\": \"x\"}")) assertEquals(List.of(), read(odd), odd);
        assertEquals(1, read("[null, 3, \"x\", [], {}, {\"uuid\": \"nobody\", \"title\": \"x\"}, {\"uuid\": null, \"title\": \"x\"},"
                + "{\"uuid\": \"" + STEVE + "\"}, {\"uuid\": \"" + STEVE + "\", \"title\": {\"a\": 1}}, {\"uuid\": \"" + STEVE + "\", \"title\": \" \\n \"},"
                + "{\"uuid\": \"" + STEVE + "\", \"title\": \"100 deaths\", \"url\": [1]}]").size());
    }

    @Test
    void titlesAreOneLineOfPlainText() {
        assertEquals("100 hours played", Milestone.clean("  §c100§r hours\r\n\tplayed "));
        assertEquals("100 hours", Milestone.clean("\u202e100\u200b\ue000 \u001b\u00a0\u2028hours§"));
        assertEquals("[31mred", Milestone.clean("\u001b[31mred"));
        assertEquals("bold", Milestone.clean("§\u200bbold"));
        assertEquals(Milestone.MAX_TITLE, Milestone.clean("9".repeat(500)).length());
        assertEquals("9".repeat(80), Milestone.clean("9".repeat(80)));
        String wide = Milestone.clean("🎉".repeat(500)); // two chars each; never cut in half
        assertEquals(Milestone.MAX_TITLE, wide.codePointCount(0, wide.length()));
    }

    @Test
    void onlyWebAddressesAreLinked() {
        assertEquals("https://hungersmp.com/players/Steve", Milestone.webAddress("https://hungersmp.com/players/Steve"));
        assertEquals("http://localhost:4182/players/Steve", Milestone.webAddress("http://localhost:4182/players/Steve"));
        assertEquals("https://hungersmp.com/players/%C3%89va", Milestone.webAddress("https://hungersmp.com/players/Éva"));
        assertNull(Milestone.webAddress(null));
        for (String bad : List.of("", "javascript:alert(1)", "file:///etc/passwd", "https://", "https:hungersmp.com", "//hungersmp.com", "https://a b",
                "https://hungersmp.com@evil.example/", "https://x/" + "a".repeat(300))) {
            assertNull(Milestone.webAddress(bad), bad);
        }
    }
}
