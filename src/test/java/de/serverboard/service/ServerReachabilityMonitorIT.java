package de.serverboard.service;

import com.sun.net.httpserver.HttpServer;
import de.serverboard.model.Server;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerReachabilityMonitorIT {
    @Test
    void reportsHealthyAndUnhealthyHttpResponsesWithoutLosingReachability() throws Exception {
        AtomicInteger responseCode = new AtomicInteger(200);
        HttpServer httpServer = HttpServer.create(
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
        httpServer.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(responseCode.get(), -1);
            exchange.close();
        });
        httpServer.start();

        Server server = new Server("Health test", "http://127.0.0.1:" + httpServer.getAddress().getPort() + "/health",
                "http://127.0.0.1:9990", "Alt", "");
        List<ServerReachabilityMonitor.CheckResult> results = new CopyOnWriteArrayList<>();
        CountDownLatch firstResponse = new CountDownLatch(1);
        CountDownLatch secondResponse = new CountDownLatch(1);
        try (ServerReachabilityMonitor monitor = new ServerReachabilityMonitor(
                List::of, (checked, result) -> {
                    results.add(result);
                    firstResponse.countDown();
                    if (results.size() >= 2) secondResponse.countDown();
                })) {
            monitor.checkNow(server);
            assertTrue(firstResponse.await(3, TimeUnit.SECONDS));
            assertEquals(200, results.get(0).httpStatus());
            assertTrue(results.get(0).reachable());
            assertTrue(results.get(0).healthy());

            responseCode.set(503);
            monitor.checkNow(server);
            assertTrue(secondResponse.await(3, TimeUnit.SECONDS));
            assertEquals(503, results.get(1).httpStatus());
            assertTrue(results.get(1).reachable());
            assertFalse(results.get(1).healthy());
            assertTrue(results.get(1).responseMillis() >= 0);
        } finally {
            httpServer.stop(0);
        }
    }
}
