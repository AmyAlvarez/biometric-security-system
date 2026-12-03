package edu.fit.biometric.lock;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Sends each lock's state to the Spring Boot web app: PUT {baseUrl}/api/device/lock-status with the
 * X-API-Key header, body {"device_id": lock id, "lock_state": LOCKED | UNLOCKED | UNKNOWN}.
 * Runs in the background; a network failure is printed and never affects the lock.
 */
public final class LockStatusReporter implements LockStatusListener, AutoCloseable {

    private final URI endpoint;
    private final String apiKey;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "lock-status-reporter");
        t.setDaemon(true);
        return t;
    });

    /** @param baseUrl e.g. http://127.0.0.1:8080   @param apiKey the same PI_API_KEY the web app uses */
    public LockStatusReporter(String baseUrl, String apiKey) {
        this.endpoint = URI.create(baseUrl.replaceAll("/+$", "") + "/api/device/lock-status");
        this.apiKey = apiKey;
    }

    @Override
    public void onStatus(Lock lock, LockState state, String reason) {
        String body = "{\"device_id\":\"" + lock.id() + "\",\"lock_state\":\"" + state.reported() + "\"}";
        worker.submit(() -> {
            try {
                HttpRequest req = HttpRequest.newBuilder(endpoint)
                        .timeout(Duration.ofSeconds(3))
                        .header("Content-Type", "application/json")
                        .header("X-API-Key", apiKey)
                        .PUT(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (res.statusCode() / 100 != 2) {
                    System.err.println("[report] " + lock.id() + " -> HTTP " + res.statusCode());
                }
            } catch (Exception e) {
                System.err.println("[report] " + lock.id() + " -> " + e.getClass().getSimpleName()
                        + ": " + e.getMessage());
            }
        });
    }

    @Override
    public void close() {
        worker.shutdown();
    }
}
