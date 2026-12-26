package com.hungersmplink.common;

import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.zip.GZIPOutputStream;

/** A player's own file the way the game writes it, with one of everything around the experience. */
final class PlayerFile {

    private PlayerFile() {}

    static void write(Path folder, UUID player, int level, float progress) throws IOException {
        Files.createDirectories(folder);
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(folder.resolve(player + ".dat"))))) {
            out.writeByte(10);
            out.writeUTF("");
            tag(out, 1, "OnGround").writeByte(1);
            tag(out, 2, "Air").writeShort(300);
            tag(out, 4, "Time").writeLong(5);
            tag(out, 7, "Bytes").writeInt(3);
            out.write(new byte[3]);
            tag(out, 8, "Dimension").writeUTF("minecraft:overworld \u00e9");
            tag(out, 9, "Pos").writeByte(6);
            out.writeInt(3);
            for (int i = 0; i < 3; i++) out.writeDouble(i);
            tag(out, 9, "Empty").writeByte(0);
            out.writeInt(0);
            tag(out, 9, "Inventory").writeByte(10);
            out.writeInt(2);
            for (int i = 0; i < 2; i++) {
                // An item with something of the same name, which isn't the player's.
                tag(out, 3, "XpLevel").writeInt(999);
                tag(out, 5, "XpP").writeFloat(0.9f);
                out.writeByte(0);
            }
            tag(out, 10, "abilities");
            tag(out, 5, "walkSpeed").writeFloat(0.1f);
            out.writeByte(0);
            tag(out, 11, "UUID").writeInt(4);
            for (int i = 0; i < 4; i++) out.writeInt(i);
            tag(out, 12, "Longs").writeInt(1);
            out.writeLong(1);
            tag(out, 5, "XpP").writeFloat(progress);
            tag(out, 3, "XpTotal").writeInt(4000);
            tag(out, 3, "XpLevel").writeInt(level);
            tag(out, 3, "Score").writeInt(1);
            out.writeByte(0);
        }
    }

    private static DataOutputStream tag(DataOutputStream out, int type, String name) throws IOException {
        out.writeByte(type);
        out.writeUTF(name);
        return out;
    }
}
