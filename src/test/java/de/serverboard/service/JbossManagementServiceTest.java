package de.serverboard.service;

import de.serverboard.model.Deployment;
import de.serverboard.model.Server;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JbossManagementServiceTest {
    private final Server server = new Server("Test", "http://localhost:8080", "http://localhost:9990", "Alt", "");

    @Test
    void mapsProductAndRuntimeAttributesFromManagementResponses() throws Exception {
        List<String> commands = new ArrayList<>();
        JbossManagementService service = new JbossManagementService((ignored, command) -> {
            commands.add(command);
            return switch (command) {
                case ":product-info" -> response(Map.of(
                        "product-name", "JBoss EAP", "product-version", "8.1.0", "release-version", "8.1.0.GA"));
                default -> response(Map.of(
                        "server-state", "running", "launch-type", "STANDALONE", "host-name", "test-host",
                        "java-version", "17", "process-type", "Server", "running-mode", "NORMAL"));
            };
        });

        JbossManagementService.ServerInfo info = service.readServerInfo(server);

        assertEquals("JBoss EAP", info.productName());
        assertEquals("8.1.0", info.productVersion());
        assertEquals("8.1.0.GA", info.releaseVersion());
        assertEquals("running", info.serverState());
        assertEquals("test-host", info.hostName());
        assertEquals(List.of(":product-info", ":read-resource(include-runtime=true,attributes-only=true)"), commands);
    }

    @Test
    void mapsEnabledFailedAndDisabledDeploymentsIntoRuntimeTiles() throws Exception {
        Map<String, Object> deployments = new LinkedHashMap<>();
        deployments.put("a.war", Map.of("name", "a.war", "enabled", true, "status", "OK"));
        deployments.put("b.war", Map.of("name", "b.war", "enabled", false, "status", "STOPPED"));
        deployments.put("c.war", Map.of("name", "c.war", "enabled", true, "status", "FAILED"));
        List<String> commands = new ArrayList<>();
        JbossManagementService service = new JbossManagementService((ignored, command) -> {
            commands.add(command);
            return response(deployments);
        });

        List<Deployment> result = service.readDeployments(server);

        assertEquals(List.of("a.war", "b.war", "c.war"), result.stream().map(Deployment::getName).toList());
        assertTrue(result.get(0).isDeployed());
        assertEquals("Deployed", result.get(0).getRuntimeStatus());
        assertEquals("Undeployed", result.get(1).getRuntimeStatus());
        assertEquals("Failed", result.get(2).getRuntimeStatus());
        assertEquals(":read-children-resources(child-type=deployment,include-runtime=true)", commands.get(0));
    }

    private Map<String, Object> response(Map<String, Object> result) {
        return Map.of("outcome", "success", "result", result);
    }
}
