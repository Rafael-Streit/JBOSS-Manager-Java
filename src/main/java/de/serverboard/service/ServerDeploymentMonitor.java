package de.serverboard.service;

import de.serverboard.model.Deployment;
import de.serverboard.model.Server;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.function.Supplier;

/** Periodically synchronizes standalone deployment state from the management model. */
public final class ServerDeploymentMonitor implements AutoCloseable {
    private final Supplier<List<Server>> servers;
    private final JbossManagementService management;
    private final BiConsumer<Server, SyncResult> listener;
    private final Set<Server> inFlight = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "jboss-desk-deployment-timer");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService workers = Executors.newFixedThreadPool(2, r -> {
        Thread thread = new Thread(r, "jboss-desk-deployment-sync");
        thread.setDaemon(true);
        return thread;
    });

    public ServerDeploymentMonitor(Supplier<List<Server>> servers, JbossManagementService management,
                                   BiConsumer<Server, SyncResult> listener) {
        this.servers = servers;
        this.management = management;
        this.listener = listener;
    }

    public void start() {
        scheduler.scheduleAtFixedRate(this::syncAll, 0, 1, TimeUnit.MINUTES);
    }

    public void syncNow(Server server) {
        if (!inFlight.add(server)) return;
        workers.submit(() -> {
            try {
                List<Deployment> result = management.readDeployments(server);
                listener.accept(server, new SyncResult(result, ""));
            } catch (Exception ex) {
                // Preserve the last known deployment snapshot while the server is unavailable.
                String message = ex.getMessage() == null ? "Management-Abfrage fehlgeschlagen" : ex.getMessage();
                listener.accept(server, new SyncResult(null, message));
            } finally {
                inFlight.remove(server);
            }
        });
    }

    private void syncAll() {
        for (Server server : List.copyOf(servers.get())) syncNow(server);
    }

    @Override public void close() {
        scheduler.shutdownNow();
        workers.shutdownNow();
    }

    public record SyncResult(List<Deployment> deployments, String error) { }
}
