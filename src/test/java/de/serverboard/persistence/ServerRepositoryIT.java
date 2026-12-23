package de.serverboard.persistence;

import de.serverboard.model.Deployment;
import de.serverboard.model.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerRepositoryIT {
    @TempDir
    Path temporaryDirectory;

    @Test
    void persistsSeparatedAddressesAndLiveAndLocalDeployments() throws Exception {
        Path file = temporaryDirectory.resolve("servers.json");
        ServerRepository repository = new ServerRepository(file);
        Server server = new Server("Integration", "http://localhost:8080", "http://localhost:9990", "Alt", "memo");
        server.setDeploymentsSyncedAt("2026-12-18T10:15:30Z");
        server.getDeployments().add(new Deployment("app.war", true, true, "Deployed"));
        server.getDeployments().add(new Deployment("operator-note.war", false));

        repository.save(List.of(server));
        Server loaded = repository.load().get(0);

        assertEquals("http://localhost:8080", loaded.getUrl());
        assertEquals("http://localhost:9990", loaded.getManagementUrl());
        assertEquals("memo", loaded.getLegacyNotes());
        assertTrue(loaded.isDeploymentsSynchronized());
        assertEquals("2026-12-18T10:15:30Z", loaded.getDeploymentsSyncedAt());
        assertEquals(2, loaded.getDeployments().size());
        assertTrue(loaded.getDeployments().get(0).isLive());
        assertFalse(loaded.getDeployments().get(1).isLive());
        assertFalse(Files.exists(file.resolveSibling("servers.json.tmp")));
    }

    @Test
    void readsOldJsonAndInfersTheManagementAddress() throws Exception {
        Path file = temporaryDirectory.resolve("servers.json");
        Files.writeString(file, """
                {"formatVersion":1,"servers":[{"name":"Old","url":"http://localhost:9990",
                "status":"In Verwendung","notes":"old data","deployments":[
                {"name":"legacy.war","deployed":true}]}]}
                """, StandardCharsets.UTF_8);

        Server loaded = new ServerRepository(file).load().get(0);

        assertEquals("http://localhost:8080", loaded.getUrl());
        assertEquals("http://localhost:9990", loaded.getManagementUrl());
        assertEquals("legacy.war", loaded.getDeployments().get(0).getName());
        assertFalse(loaded.getDeployments().get(0).isLive());
    }

    @Test
    void migratesLegacyTsvOnFirstLoad() throws Exception {
        Path json = temporaryDirectory.resolve("servers.json");
        Path tsv = temporaryDirectory.resolve("servers.tsv");
        String row = String.join("\t", encode("TSV"), encode("http://localhost:9990"),
                encode("Alt"), encode("legacy"), "");
        Files.writeString(tsv, row + System.lineSeparator(), StandardCharsets.UTF_8);

        Server migrated = new ServerRepository(json, tsv).load().get(0);

        assertEquals("TSV", migrated.getName());
        assertEquals("http://localhost:8080", migrated.getUrl());
        assertEquals("http://localhost:9990", migrated.getManagementUrl());
        assertTrue(Files.exists(json));
        assertTrue(Files.readString(json).contains("applicationUrl"));
    }

    private String encode(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes(StandardCharsets.UTF_8));
    }
}
