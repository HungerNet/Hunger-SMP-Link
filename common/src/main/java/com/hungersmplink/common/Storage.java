package com.hungersmplink.common;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The mod's {@code storage/} folder, readable by the server's user only where the file system
 * supports it: {@code token} (the server's secret), {@code sent.json} (which statistics HungerNet
 * has already), {@code hidden.json} (who hides theirs) and {@code milestones.json} (what is still
 * to be announced).
 */
public final class Storage {

    /** Looks like a token from Admin > Minecraft; catches a copied line with something missing. */
    private static final Pattern TOKEN = Pattern.compile("hnmc_[A-Za-z0-9_-]{20,200}");

    private final Path folder;

    public Storage(Path configFolder) {
        this.folder = configFolder.resolve("storage");
    }

    public static boolean isToken(String value) {
        return value != null && TOKEN.matcher(value).matches();
    }

    /** The saved token, or null. */
    public String token() throws IOException {
        Path file = folder.resolve("token");
        if (Files.notExists(file)) return null;
        String value = Files.readString(file).trim();
        return isToken(value) ? value : null;
    }

    public void saveToken(String token) throws IOException {
        write("token", token + "\n");
    }

    public void deleteToken() throws IOException {
        Files.deleteIfExists(folder.resolve("token"));
    }

    /** The contents of a file in the folder, or null. */
    public String read(String name) throws IOException {
        Path file = folder.resolve(name);
        return Files.exists(file) ? Files.readString(file) : null;
    }

    /** Replaces the file in one step: a crash leaves the old contents or the new ones, not half. */
    public synchronized void write(String name, String contents) throws IOException {
        Files.createDirectories(folder);
        ownerOnly(folder, "rwx");
        Path temporary = Files.createTempFile(folder, name, ".tmp");
        try {
            ownerOnly(temporary, "rw");
            Files.writeString(temporary, contents);
            try {
                Files.move(temporary, folder.resolve(name), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temporary, folder.resolve(name), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void ownerOnly(Path path, String rights) throws IOException {
        Set<PosixFilePermission> permissions = rights.equals("rwx")
                ? Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE, PosixFilePermission.OWNER_EXECUTE)
                : Set.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE);
        try {
            Files.setPosixFilePermissions(path, permissions);
        } catch (UnsupportedOperationException ignored) {
            // Windows: the folder inherits the server folder's access rules.
        }
    }
}
