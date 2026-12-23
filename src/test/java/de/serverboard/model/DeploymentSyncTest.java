package de.serverboard.model;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeploymentSyncTest {
    @Test
    void replacesLiveSnapshotAndPreservesUnrelatedLocalNotes() {
        Server server = new Server("Local", "http://localhost:8080", "http://localhost:9990", "Alt", "");
        Deployment local = new Deployment("operator-note.war", false);
        server.getDeployments().add(local);
        server.getDeployments().add(new Deployment("removed.war", true, true, "Deployed"));

        boolean changed = server.replaceLiveDeployments(List.of(
                new Deployment("orders.war", true, true, "Deployed"),
                new Deployment("broken.war", false, true, "Failed")));

        assertTrue(changed);
        assertTrue(server.isDeploymentsSynchronized());
        assertFalse(server.getDeploymentsSyncedAt().isBlank());
        assertEquals(3, server.getDeployments().size());
        assertTrue(server.getDeployments().contains(local));
        assertTrue(server.getDeployments().stream().noneMatch(d -> d.getName().equals("removed.war")));
        assertTrue(server.getDeployments().stream().anyMatch(d -> d.getName().equals("broken.war")
                && "Failed".equals(d.getRuntimeStatus())));
    }

    @Test
    void liveDeploymentReplacesConflictingLocalNoteCaseInsensitively() {
        Server server = new Server("Local", "http://localhost:8080", "http://localhost:9990", "Alt", "");
        server.getDeployments().add(new Deployment("Orders.war", false));

        server.replaceLiveDeployments(List.of(new Deployment("orders.war", true, true, "Deployed")));

        assertEquals(1, server.getDeployments().size());
        assertTrue(server.getDeployments().get(0).isLive());
        assertTrue(server.getDeployments().get(0).isDeployed());
    }

    @Test
    void identicalSnapshotDoesNotReportAContentChange() {
        Server server = new Server("Local", "http://localhost:8080", "http://localhost:9990", "Alt", "");
        List<Deployment> snapshot = List.of(new Deployment("app.war", true, true, "Deployed"));

        assertTrue(server.replaceLiveDeployments(snapshot));
        assertFalse(server.replaceLiveDeployments(snapshot));
    }
}
