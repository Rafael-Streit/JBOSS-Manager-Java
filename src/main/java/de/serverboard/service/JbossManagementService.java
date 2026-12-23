package de.serverboard.service;

import de.serverboard.model.Server;
import de.serverboard.model.Deployment;
import de.serverboard.persistence.Json;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.concurrent.atomic.AtomicReference;

/** Queries server facts and log tails through the JBoss management CLI. */
public final class JbossManagementService {
    private static final Duration CLI_TIMEOUT = Duration.ofSeconds(25);
    private static final Pattern ANSI = Pattern.compile("\\u001B\\[[;\\d]*m");
    private final LocalServerController localServerController = new LocalServerController();
    private final CommandRunner commandRunner;

    public JbossManagementService() {
        this.commandRunner = this::runJson;
    }

    JbossManagementService(CommandRunner commandRunner) {
        this.commandRunner = commandRunner;
    }

    public ServerInfo readServerInfo(Server server) throws IOException, InterruptedException {
        long started = System.nanoTime();
        Map<String, Object> product = resultMap(commandRunner.execute(server, ":product-info"));
        Map<String, Object> root = resultMap(commandRunner.execute(server,
                ":read-resource(include-runtime=true,attributes-only=true)"));
        Map<String, Object> values = new LinkedHashMap<>(product);
        values.putAll(root);
        return new ServerInfo(
                value(values, "product-name", "Product name"),
                value(values, "product-version", "productVersion"),
                value(values, "release-version", "product-release-version"),
                formatValue(first(values, "channel-versions", "channelVersions")),
                value(values, "server-state", "serverState"),
                value(values, "launch-type", "standalone-or-domain"),
                value(values, "process-type", "processType"),
                value(values, "host-name", "hostName"),
                value(values, "java-version", "javaVersion"),
                value(values, "running-mode", "runningMode"),
                TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started));
    }

    /** Reads the deployments registered directly on a standalone server. */
    public List<Deployment> readDeployments(Server server) throws IOException, InterruptedException {
        Map<String, Object> deployments = resultMap(commandRunner.execute(server,
                ":read-children-resources(child-type=deployment,include-runtime=true)"));
        List<Deployment> result = new ArrayList<>();
        for (Map.Entry<String, Object> entry : deployments.entrySet()) {
            if (!(entry.getValue() instanceof Map<?, ?> values)) continue;
            String name = stringValue(values.get("name"), entry.getKey());
            if (name.isBlank()) continue;
            boolean enabled = Boolean.TRUE.equals(values.get("enabled"));
            String rawStatus = stringValue(values.get("status"), "");
            String status = !enabled ? "Undeployed"
                    : rawStatus.isBlank() || rawStatus.equalsIgnoreCase("OK") ? "Deployed"
                    : rawStatus.equalsIgnoreCase("FAILED") ? "Failed" : rawStatus;
            result.add(new Deployment(name, status.equals("Deployed"), true, status));
        }
        result.sort(java.util.Comparator.comparing(Deployment::getName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    private String stringValue(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }

    public String readLogTail(Server server, int lineCount) throws IOException, InterruptedException {
        if (lineCount < 1 || lineCount > 5000) throw new IllegalArgumentException("Ungültige Logzeilen-Anzahl");
        if (localServerController.isLocal(server)) {
            Path currentLog = ServerRuntimePaths.logFile(server);
            if (Files.isRegularFile(currentLog)) return readLocalTail(currentLog, lineCount);
            String home = System.getenv("JBOSS_HOME");
            if (home != null && !home.isBlank()) {
                Path previousLog = Path.of(home, "standalone", "log", "server.log");
                if (Files.isRegularFile(previousLog)) return readLocalTail(previousLog, lineCount);
            }
        }

        Object response = commandRunner.execute(server,
                "/subsystem=logging/log-file=server.log:read-log-file(lines=" + lineCount + ",tail=true)");
        Object result = response instanceof Map<?, ?> map ? map.get("result") : null;
        if (result instanceof List<?> lines) {
            List<String> text = new ArrayList<>();
            for (Object line : lines) text.add(String.valueOf(line));
            return String.join(System.lineSeparator(), text);
        }
        if (result instanceof String text) return text;
        throw new IOException("JBoss hat keinen lesbaren Inhalt für server.log zurückgegeben.");
    }

    private String readLocalTail(Path file, int lineCount) throws IOException {
        long size = Files.size(file);
        int maxBytes = 2 * 1024 * 1024;
        long offset = Math.max(0, size - maxBytes);
        byte[] bytes;
        try (var channel = Files.newByteChannel(file)) {
            channel.position(offset);
            java.nio.ByteBuffer buffer = java.nio.ByteBuffer.allocate((int) (size - offset));
            while (buffer.hasRemaining() && channel.read(buffer) >= 0) { /* read tail */ }
            bytes = buffer.array();
        }
        String text = new String(bytes, StandardCharsets.UTF_8);
        String[] lines = text.split("\\R", -1);
        int start = Math.max(0, lines.length - lineCount - (offset > 0 ? 1 : 0));
        return String.join(System.lineSeparator(), java.util.Arrays.copyOfRange(lines, start, lines.length)).stripTrailing();
    }

    private Object runJson(Server server, String command) throws IOException, InterruptedException {
        String home = System.getenv("JBOSS_HOME");
        if (home == null || home.isBlank()) throw new IOException("JBOSS_HOME ist nicht gesetzt.");
        Path cli = Path.of(home, "bin", "jboss-cli.bat");
        if (!Files.isRegularFile(cli)) throw new IOException("JBoss CLI nicht gefunden: " + cli);

        String controller = controllerAddress(server.getManagementUrl());
        String script = "$cli = '" + psQuote(cli.toString()) + "'; "
                + "$controller = '" + psQuote(controller) + "'; "
                + "$command = '" + psQuote(command) + "'; "
                + "& $cli --connect ('--controller=' + $controller) --output-json ('--command=' + $command) 2>&1; "
                + "exit $LASTEXITCODE";
        String encoded = java.util.Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
        Process process = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive",
                "-EncodedCommand", encoded).redirectErrorStream(true).start();
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        AtomicReference<IOException> readFailure = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            try {
                process.getInputStream().transferTo(captured);
            } catch (IOException ex) {
                readFailure.set(ex);
            }
        }, "jboss-desk-cli-output");
        reader.setDaemon(true);
        reader.start();
        if (!process.waitFor(CLI_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS)) {
            process.destroyForcibly();
            reader.join(2_000);
            throw new IOException("Die JBoss-Management-Abfrage hat zu lange gedauert.");
        }
        reader.join(5_000);
        if (reader.isAlive()) throw new IOException("Die Ausgabe der JBoss-Management-CLI blieb geöffnet.");
        if (readFailure.get() != null) throw readFailure.get();
        String text = captured.toString(StandardCharsets.UTF_8).replace("\uFEFF", "");
        if (process.exitValue() != 0) {
            String message = text.lines().filter(line -> !line.isBlank()).reduce((a, b) -> b).orElse("Unbekannter CLI-Fehler");
            throw new IOException("Management-CLI fehlgeschlagen: " + message.trim());
        }
        return parseCliJson(text);
    }

    private Object parseCliJson(String text) throws IOException {
        String clean = ANSI.matcher(text).replaceAll("").trim();
        int start = clean.indexOf('{');
        int end = clean.lastIndexOf('}');
        if (start < 0 || end < start) throw new IOException("Die Management-CLI lieferte keine JSON-Antwort: " + clean);
        Object parsed;
        try {
            parsed = Json.parse(clean.substring(start, end + 1));
        } catch (IllegalArgumentException ex) {
            throw new IOException("Die Antwort der Management-CLI konnte nicht gelesen werden.", ex);
        }
        if (parsed instanceof Map<?, ?> response && "failed".equals(response.get("outcome"))) {
            throw new IOException("JBoss-Management meldet: " + String.valueOf(response.get("failure-description")));
        }
        return parsed;
    }

    private Map<String, Object> resultMap(Object response) throws IOException {
        if (!(response instanceof Map<?, ?> root) || !(root.get("result") instanceof Map<?, ?> result)) {
            throw new IOException("JBoss hat keine Serverinformationen zurückgegeben.");
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        result.forEach((key, value) -> copy.put(String.valueOf(key), value));
        return copy;
    }

    private Object first(Map<String, Object> values, String... names) {
        for (String name : names) if (values.containsKey(name)) return values.get(name);
        return null;
    }

    private String value(Map<String, Object> values, String... names) {
        Object result = first(values, names);
        return result == null ? "Nicht verfügbar" : formatValue(result);
    }

    private String formatValue(Object value) {
        if (value == null) return "Nicht verfügbar";
        if (value instanceof Map<?, ?> map) {
            List<String> entries = new ArrayList<>();
            map.forEach((key, item) -> entries.add(key + ": " + item));
            return String.join(" · ", entries);
        }
        if (value instanceof List<?> list) return list.stream().map(String::valueOf).reduce((a, b) -> a + " · " + b).orElse("");
        return String.valueOf(value);
    }

    private String controllerAddress(String url) {
        URI endpoint = URI.create(url);
        int port = endpoint.getPort() >= 0 ? endpoint.getPort()
                : ("https".equalsIgnoreCase(endpoint.getScheme()) ? 9993 : 9990);
        return ("https".equalsIgnoreCase(endpoint.getScheme()) ? "remote+https://" : "")
                + endpoint.getHost() + ":" + port;
    }

    private String psQuote(String value) { return value.replace("'", "''"); }

    public record ServerInfo(String productName, String productVersion, String releaseVersion,
                             String channelVersions, String serverState, String launchType,
                             String processType, String hostName, String javaVersion,
                             String runningMode, long responseMillis) { }

    @FunctionalInterface
    interface CommandRunner {
        Object execute(Server server, String command) throws IOException, InterruptedException;
    }
}
