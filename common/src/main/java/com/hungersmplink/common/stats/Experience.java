package com.hungersmplink.common.stats;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.GZIPInputStream;

/**
 * The level a player has right now. Minecraft's statistics don't have it, so it comes from the
 * player's own file, where {@code XpLevel} is the level and {@code XpP} how much of the next one
 * is done. The rest of that file (position, inventory, ...) is skipped over, never kept.
 */
final class Experience {

    /** Deeper than anything the game writes. */
    private static final int MAX_DEPTH = 512;

    private static final int END = 0, BYTE = 1, SHORT = 2, INT = 3, LONG = 4, FLOAT = 5, DOUBLE = 6, BYTE_ARRAY = 7,
            STRING = 8, LIST = 9, COMPOUND = 10, INT_ARRAY = 11, LONG_ARRAY = 12;

    private Experience() {}

    /**
     * In hundredths of a level: 3450 is halfway from level 34 to 35. Null when it can't be read.
     *
     * @param statistics the player's statistics file. The game saves the player's own file just
     *     before it, in {@code players/data} next to {@code players/stats} from Minecraft 26.1 on,
     *     and in {@code playerdata} next to {@code stats} before that
     */
    static Long centilevels(Path statistics, UUID player) {
        Path folder = statistics.toAbsolutePath().getParent();
        for (String name : new String[] {"data", "playerdata"}) {
            Path file = folder.resolveSibling(name).resolve(player + ".dat");
            if (Files.isRegularFile(file)) return read(file);
        }
        return null;
    }

    private static Long read(Path file) {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new GZIPInputStream(Files.newInputStream(file))))) {
            if (in.readUnsignedByte() != COMPOUND) return null;
            in.skipNBytes(in.readUnsignedShort()); // the root's name
            Integer level = null;
            Float progress = null;
            while (level == null || progress == null) {
                int type = in.readUnsignedByte();
                if (type == END) return null;
                String name = in.readUTF();
                if (type == INT && name.equals("XpLevel")) level = in.readInt();
                else if (type == FLOAT && name.equals("XpP")) progress = in.readFloat();
                else skip(in, type, 0);
            }
            // Never the next level: progress can be a hair under 1, and other mods write anything.
            long part = Float.isNaN(progress) ? 0 : (long) Math.clamp(Math.floor(progress * 100.0), 0, 99);
            return Math.max(0, level) * 100L + part;
        } catch (IOException | RuntimeException e) {
            return null; // being written right now, or damaged
        }
    }

    private static void skip(DataInputStream in, int type, int depth) throws IOException {
        if (depth > MAX_DEPTH) throw new IOException("Nested too deeply");
        switch (type) {
            case BYTE -> in.skipNBytes(1);
            case SHORT -> in.skipNBytes(2);
            case INT, FLOAT -> in.skipNBytes(4);
            case LONG, DOUBLE -> in.skipNBytes(8);
            case BYTE_ARRAY -> in.skipNBytes(length(in));
            case INT_ARRAY -> in.skipNBytes(length(in) * 4);
            case LONG_ARRAY -> in.skipNBytes(length(in) * 8);
            case STRING -> in.skipNBytes(in.readUnsignedShort());
            case LIST -> {
                int items = in.readUnsignedByte();
                long count = length(in);
                if (items == END) return;
                for (long i = 0; i < count; i++) skip(in, items, depth + 1);
            }
            case COMPOUND -> {
                for (int item = in.readUnsignedByte(); item != END; item = in.readUnsignedByte()) {
                    in.skipNBytes(in.readUnsignedShort());
                    skip(in, item, depth + 1);
                }
            }
            default -> throw new IOException("Unknown type " + type);
        }
    }

    private static long length(DataInputStream in) throws IOException {
        return Math.max(0, in.readInt());
    }
}
