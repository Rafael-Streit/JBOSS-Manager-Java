package de.serverboard.service;

import de.serverboard.model.Server;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerDeploymentMonitorIT {
    @Test
    void synchronizesManagementDeploymentStateAsynchronously() throws Exception {
        Server server = new Server("Integration", "http://localhost:8080", "http://localhost:9990", "Alt", "");
        Map<String, Object> response = Map.of("outcome", "success", "result", Map.of(
                "orders.war", Map.of("name", "orders.war", "enabled", true, "status", "OK")));
        JbossManagementService management = new JbossManagementService((ignored, command) -> response);
        CountDownLatch completed = new CountDownLatch(1);
        AtomicReference<ServerDeploymentMonitor.SyncResult> observed = new AtomicReference<>();

        try (ServerDeploymentMonitor monitor = new ServerDeploymentMonitor(
                List::of, management, (checked, result) -> {
                    observed.set(result);
                    completed.countDown();
                })) {
            monitor.syncNow(server);
            assertTrue(completed.await(3, TimeUnit.SECONDS));
        }

        ServerDeploymentMonitor.SyncResult result = observed.get();
        assertNotNull(result);
        assertTrue(result.error().isBlank());
        assertEquals("orders.war", result.deployments().get(0).getName());
        assertTrue(result.deployments().get(0).isLive());
        assertTrue(result.deployments().get(0).isDeployed());
    }
}
