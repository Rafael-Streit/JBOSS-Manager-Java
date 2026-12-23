package de.serverboard.service;

import de.serverboard.model.Server;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.HttpURLConnection;
import java.net.URL;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Checks each saved endpoint using a short TCP connection attempt. */
public final class ServerReachabilityMonitor implements AutoCloseable {
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(3);
    private static final Duration POLL_INTERVAL = Duration.ofMinutes(1);
    private final Supplier<List<Server>> servers;
    private final BiConsumer<Server, CheckResult> listener;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "jboss-desk-monitor-timer");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService workers = Executors.newFixedThreadPool(4, r -> {
        Thread thread = new Thread(r, "jboss-desk-monitor");
        thread.setDaemon(true);
        return thread;
    });
    private ScheduledFuture<?> regularPoll;

    public ServerReachabilityMonitor(Supplier<List<Server>> servers, BiConsumer<Server, CheckResult> listener) {
        this.servers = servers;
        this.listener = listener;
    }

    public void start() {
        regularPoll = scheduler.scheduleAtFixedRate(this::checkAll, 0,
                POLL_INTERVAL.toSeconds(), TimeUnit.SECONDS);
    }

    public void checkNow(Server server) {
        workers.submit(() -> checkAndNotify(server));
    }

    /** Polls every five seconds until the expected state is found or the timeout expires. */
    public void watchFor(Server server, boolean expectedReachable, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        scheduler.execute(() -> watchCheck(server, expectedReachable, deadline));
    }

    private void watchCheck(Server server, boolean expectedReachable, long deadline) {
        workers.submit(() -> {
            CheckResult result = check(server);
            listener.accept(server, result);
            if (result.reachable() != expectedReachable && System.nanoTime() < deadline) {
                scheduler.schedule(() -> watchCheck(server, expectedReachable, deadline), 5, TimeUnit.SECONDS);
            }
        });
    }

    private void checkAll() {
        for (Server server : List.copyOf(servers.get())) checkNow(server);
    }

    private void checkAndNotify(Server server) {
        listener.accept(server, check(server));
    }

    private CheckResult check(Server server) {
        long started = System.nanoTime();
        HttpURLConnection connection = null;
        try {
            URI endpoint = URI.create(server.getUrl());
            URL url = endpoint.toURL();
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("HEAD");
            connection.setConnectTimeout((int) CONNECT_TIMEOUT.toMillis());
            connection.setReadTimeout((int) CONNECT_TIMEOUT.toMillis());
            connection.setInstanceFollowRedirects(true);
            connection.setRequestProperty("User-Agent", "JBoss-Desk/1.5");
            int status = connection.getResponseCode();
            if (status == HttpURLConnection.HTTP_BAD_METHOD || status == HttpURLConnection.HTTP_NOT_IMPLEMENTED) {
                connection.disconnect();
                connection = (HttpURLConnection) url.openConnection();
                connection.setRequestMethod("GET");
                connection.setRequestProperty("Range", "bytes=0-0");
                connection.setConnectTimeout((int) CONNECT_TIMEOUT.toMillis());
                connection.setReadTimeout((int) CONNECT_TIMEOUT.toMillis());
                connection.setInstanceFollowRedirects(true);
                connection.setRequestProperty("User-Agent", "JBoss-Desk/1.5");
                status = connection.getResponseCode();
            }
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            return new CheckResult(true, status, status >= 200 && status < 400, elapsed, "");
        } catch (IOException | IllegalArgumentException ex) {
            boolean tcpReachable = tcpReachable(server.getUrl());
            long elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
            return new CheckResult(tcpReachable, null, false, elapsed,
                    tcpReachable ? "HTTP/TLS: " + shortError(ex.getMessage()) : shortError(ex.getMessage()));
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private boolean tcpReachable(String url) {
        try {
            URI endpoint = URI.create(url);
            int port = endpoint.getPort();
            if (port < 0) port = "https".equalsIgnoreCase(endpoint.getScheme()) ? 443 : 80;
            String host = endpoint.getHost();
            if (host != null && host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), (int) CONNECT_TIMEOUT.toMillis());
                return true;
            }
        } catch (IOException | IllegalArgumentException ex) {
            return false;
        }
    }

    private String shortError(String message) {
        if (message == null || message.isBlank()) return "HTTP-Prüfung fehlgeschlagen";
        return message.length() > 100 ? message.substring(0, 97) + "…" : message;
    }

    public record CheckResult(boolean reachable, Integer httpStatus, boolean healthy,
                              long responseMillis, String detail) { }

    @Override public void close() {
        if (regularPoll != null) regularPoll.cancel(true);
        scheduler.shutdownNow();
        workers.shutdownNow();
    }
}
