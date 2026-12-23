package de.serverboard.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ServerTest {
    @Test
    void acceptsValidHttpAndIpv6Urls() {
        assertTrue(Server.isValidUrl("http://localhost:8080/app"));
        assertTrue(Server.isValidUrl("https://example.internal:9993"));
        assertTrue(Server.isValidUrl("http://[::1]:8080"));
    }

    @Test
    void rejectsMalformedUrlsAndInvalidPorts() {
        assertFalse(Server.isValidUrl("localhost:8080"));
        assertFalse(Server.isValidUrl("ftp://localhost:21"));
        assertFalse(Server.isValidUrl("http://localhost:0"));
        assertFalse(Server.isValidUrl("http://localhost:65536"));
        assertFalse(Server.isValidUrl("http://999.1.1.1:8080"));
        assertFalse(Server.isValidUrl("http://bad host:8080"));
    }

    @Test
    void migratesLegacyManagementAddressesToSeparateEndpoints() {
        Server http = new Server("Local", "http://localhost:9990", "In Verwendung", "note");
        assertEquals("http://localhost:8080", http.getUrl());
        assertEquals("http://localhost:9990", http.getManagementUrl());

        Server https = new Server("Secure", "http://eap.internal:9993", "Alt", "");
        assertEquals("https://eap.internal:8443", https.getUrl());
        assertEquals("https://eap.internal:9993", https.getManagementUrl());
    }

    @Test
    void validatesBothAddressesInTheNewConstructor() {
        assertThrows(IllegalArgumentException.class,
                () -> new Server("Bad", "http://localhost:8080", "not-a-url", "Alt", ""));
    }
}
