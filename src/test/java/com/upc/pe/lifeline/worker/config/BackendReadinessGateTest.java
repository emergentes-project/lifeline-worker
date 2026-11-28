package com.upc.pe.lifeline.worker.config;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.jms.config.JmsListenerEndpointRegistry;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import static org.mockito.Mockito.*;

class BackendReadinessGateTest {
    @Test void waitsForBackendAndPausesConsumptionAcrossAnOutage() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger status = new AtomicInteger(503);
        server.createContext("/api/v1/roles", exchange -> {
            exchange.sendResponseHeaders(status.get(), -1);
            exchange.close();
        });
        server.start();
        try {
            var registry = mock(JmsListenerEndpointRegistry.class);
            var properties = new BackendClientProperties("http://127.0.0.1:" + server.getAddress().getPort(),
                    Duration.ofSeconds(1), Duration.ofSeconds(1), "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
                    "lifeline", Duration.ofMinutes(5));
            var gate = new BackendReadinessGate(properties, registry);
            gate.checkBackend();
            gate.applicationReady();
            gate.checkBackend();
            verifyNoInteractions(registry);
            status.set(200);
            gate.checkBackend();
            gate.checkBackend();
            verify(registry, times(1)).start();
            status.set(503);
            gate.checkBackend();
            gate.checkBackend();
            verify(registry, times(1)).stop();
            status.set(200);
            gate.checkBackend();
            verify(registry, times(2)).start();
        } finally { server.stop(0); }
    }
}
