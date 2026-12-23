package de.serverboard.persistence;

import de.serverboard.model.Deployment;
import de.serverboard.model.Server;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stores server data as JSON and migrates the former TSV file on first load. */
public final class ServerRepository {
    private final Path file;
    private final Path legacyFile;

    public ServerRepository(Path file) {
        this(file, file.resolveSibling("servers.tsv"));
    }

    public ServerRepository(Path file, Path legacyFile) {
        this.file = file;
        this.legacyFile = legacyFile;
    }

    public List<Server> load() throws IOException {
        if (Files.exists(file)) return loadJson();
        if (!Files.exists(legacyFile)) return new ArrayList<>();
        List<Server> migrated = loadLegacyTsv();
        save(migrated);
        return migrated;
    }

    private List<Server> loadJson() throws IOException {
        Object parsed;
        try {
            parsed = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException ex) {
            throw new IOException("Die JSON-Serverliste ist ungültig: " + ex.getMessage(), ex);
        }
        if (!(parsed instanceof Map<?, ?> root) || !(root.get("servers") instanceof List<?> records)) {
            throw new IOException("Die JSON-Serverliste hat ein unbekanntes Format.");
        }

        List<Server> servers = new ArrayList<>();
        for (Object record : records) {
            if (!(record instanceof Map<?, ?> values)) continue;
            try {
                String applicationUrl = optionalText(values, "applicationUrl");
                if (applicationUrl.isBlank()) applicationUrl = text(values, "url");
                String managementUrl = optionalText(values, "managementUrl");
                Server server = managementUrl.isBlank()
                        ? new Server(text(values, "name"), applicationUrl, text(values, "status"), optionalText(values, "notes"))
                        : new Server(text(values, "name"), applicationUrl, managementUrl,
                                text(values, "status"), optionalText(values, "notes"));
                server.setDeploymentsSyncedAt(optionalText(values, "deploymentsSyncedAt"));
                Object deploymentValues = values.get("deployments");
                if (deploymentValues instanceof List<?> deployments) {
                    for (Object value : deployments) {
                        if (!(value instanceof Map<?, ?> deployment)) continue;
                        Object name = deployment.get("name");
                        if (name instanceof String deploymentName && !deploymentName.isBlank()) {
                            server.getDeployments().add(new Deployment(deploymentName,
                                    Boolean.TRUE.equals(deployment.get("deployed")),
                                    Boolean.TRUE.equals(deployment.get("live")),
                                    optionalText(deployment, "runtimeStatus")));
                        }
                    }
                }
                servers.add(server);
            } catch (IllegalArgumentException ex) {
                throw new IOException("Ein Servereintrag in der JSON-Liste ist ungültig: " + ex.getMessage(), ex);
            }
        }
        return servers;
    }

    private List<Server> loadLegacyTsv() throws IOException {
        List<Server> servers = new ArrayList<>();
        for (String line : Files.readAllLines(legacyFile, StandardCharsets.UTF_8)) {
            try {
                String[] columns = line.split("\t", -1);
                if (columns.length < 4) continue;
                Server server = new Server(decode(columns[0]), decode(columns[1]), decode(columns[2]), decode(columns[3]));
                if (columns.length >= 5 && !columns[4].isBlank()) {
                    for (String entry : columns[4].split(";")) {
                        int separator = entry.lastIndexOf('.');
                        if (separator <= 0) continue;
                        server.getDeployments().add(new Deployment(decode(entry.substring(0, separator)),
                                entry.substring(separator + 1).equals("D")));
                    }
                }
                servers.add(server);
            } catch (IllegalArgumentException ignored) {
                // Preserve readable entries; malformed legacy rows are ignored.
            }
        }
        return servers;
    }

    public void save(List<Server> servers) throws IOException {
        Files.createDirectories(file.getParent());
        List<Object> records = new ArrayList<>();
        for (Server server : servers) {
            Map<String, Object> record = new LinkedHashMap<>();
            record.put("name", server.getName());
            record.put("applicationUrl", server.getUrl());
            record.put("managementUrl", server.getManagementUrl());
            record.put("status", server.getStatus());
            record.put("notes", server.getLegacyNotes());
            record.put("deploymentsSyncedAt", server.getDeploymentsSyncedAt());
            List<Object> deployments = new ArrayList<>();
            for (Deployment deployment : server.getDeployments()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", deployment.getName());
                item.put("deployed", deployment.isDeployed());
                item.put("live", deployment.isLive());
                item.put("runtimeStatus", deployment.getRuntimeStatus());
                deployments.add(item);
            }
            record.put("deployments", deployments);
            records.add(record);
        }
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("formatVersion", 2);
        document.put("servers", records);
        Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
        Files.writeString(temporary, Json.write(document) + System.lineSeparator(), StandardCharsets.UTF_8);
        try {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicMoveUnavailable) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private String text(Map<?, ?> values, String key) throws IOException {
        Object value = values.get(key);
        if (!(value instanceof String text)) throw new IOException("Fehlender Textwert: " + key);
        return text;
    }

    private String optionalText(Map<?, ?> values, String key) {
        Object value = values.get(key);
        return value instanceof String text ? text : "";
    }

    private String decode(String value) {
        return new String(Base64.getDecoder().decode(value), StandardCharsets.UTF_8);
    }
}
