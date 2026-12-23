package de.serverboard.service;

import de.serverboard.model.Server;

import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

/** Writable per-endpoint runtime paths for locally launched standalone servers. */
public final class ServerRuntimePaths {
    private ServerRuntimePaths() { }

    public static Path baseDirectory(Server server) {
        String id = UUID.nameUUIDFromBytes(server.getManagementUrl().toLowerCase(Locale.ROOT)
                .getBytes(StandardCharsets.UTF_8)).toString();
        return Path.of(System.getProperty("user.home"), ".jboss-desk", "runtime", id);
    }

    public static Path logFile(Server server) {
        return baseDirectory(server).resolve("log").resolve("server.log");
    }
}
