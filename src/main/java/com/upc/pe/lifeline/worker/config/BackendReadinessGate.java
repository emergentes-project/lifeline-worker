package com.upc.pe.lifeline.worker.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jms.config.JmsListenerEndpointRegistry;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Do not exhaust message delivery attempts while the API is stopped or warming up. */
@Component
public class BackendReadinessGate {
    private static final Logger LOGGER = LoggerFactory.getLogger(BackendReadinessGate.class);
    private final JmsListenerEndpointRegistry listeners;
    private final HttpClient client;
    private final HttpRequest probe;
    private volatile boolean applicationReady;
    private boolean consuming;
    private boolean waitingLogged;

    public BackendReadinessGate(BackendClientProperties backend, JmsListenerEndpointRegistry listeners) {
        this.listeners = listeners;
        this.client = HttpClient.newBuilder().connectTimeout(backend.connectTimeout()).build();
        this.probe = HttpRequest.newBuilder(URI.create(backend.backendUrl().replaceAll("/+$", "") + "/api/v1/roles"))
                .timeout(backend.readTimeout().compareTo(Duration.ofSeconds(5)) < 0
                        ? backend.readTimeout() : Duration.ofSeconds(5)).GET().build();
    }

    @EventListener(ApplicationReadyEvent.class)
    public void applicationReady() { applicationReady = true; }

    @Scheduled(fixedDelayString = "${lifeline.worker.readiness-delay:5s}")
    public void checkBackend() {
        if (!applicationReady) return;
        boolean ready = false;
        try {
            ready = client.send(probe, HttpResponse.BodyHandlers.discarding()).statusCode() == 200;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return;
        } catch (Exception exception) {
            // An unavailable API is a lifecycle condition, not a poison message.
        }
        if (ready && !consuming) {
            listeners.start();
            consuming = true;
            waitingLogged = false;
            LOGGER.info("Backend ready; message consumption started");
        } else if (!ready) {
            if (consuming) listeners.stop();
            consuming = false;
            if (!waitingLogged) LOGGER.info("Waiting for backend readiness; pending jobs remain in the broker");
            waitingLogged = true;
        }
    }
}
