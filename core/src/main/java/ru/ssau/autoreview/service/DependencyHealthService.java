package ru.ssau.autoreview.service;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import javax.sql.DataSource;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

@Service
public class DependencyHealthService {
    private final DataSource dataSource;
    private final String queueUrl;
    private final String typeServiceUrl;
    private final HttpClient httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();

    public DependencyHealthService(DataSource dataSource,
            @Value("${autoreview.health.queue-url:}") String queueUrl,
            @Value("${autoreview.health.type-service-url:}") String typeServiceUrl) {
        this.dataSource = dataSource;
        this.queueUrl = queueUrl;
        this.typeServiceUrl = typeServiceUrl;
    }

    public Map<String, Object> check() {
        Map<String, String> components = new LinkedHashMap<>();
        boolean databaseUp;
        try (var connection = dataSource.getConnection()) {
            databaseUp = connection.isValid(2);
        } catch (Exception exception) { databaseUp = false; }
        components.put("database", databaseUp ? "up" : "down");
        components.put("queue", queueStatus(databaseUp));
        components.put("type_service", typeServiceStatus());
        boolean ready = components.values().stream().allMatch("up"::equals);
        return Map.of("status", ready ? "ok" : "unavailable", "components", components);
    }

    private String queueStatus(boolean databaseUp) {
        if (queueUrl.isBlank()) return "not_configured";
        if (queueUrl.equals("postgresql")) return databaseUp ? "up" : "down";
        try {
            URI uri = URI.create(queueUrl);
            // Authentication/TLS need a proper Redis client; do not claim readiness from TCP alone.
            if (!"redis".equals(uri.getScheme()) || uri.getUserInfo() != null) return "unsupported_configuration";
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(uri.getHost(), uri.getPort() < 0 ? 6379 : uri.getPort()), 2000);
                socket.setSoTimeout(2000);
                socket.getOutputStream().write("*1\r\n$4\r\nPING\r\n".getBytes(StandardCharsets.US_ASCII));
                socket.getOutputStream().flush();
                byte[] reply = socket.getInputStream().readNBytes(7);
                return "+PONG\r\n".equals(new String(reply, StandardCharsets.US_ASCII)) ? "up" : "down";
            }
        } catch (Exception exception) { return "down"; }
    }

    private String typeServiceStatus() {
        if (typeServiceUrl.isBlank()) return "not_configured";
        try {
            var request = HttpRequest.newBuilder(URI.create(typeServiceUrl))
                    .timeout(Duration.ofSeconds(2)).GET().build();
            int status = httpClient.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
            return status >= 200 && status < 300 ? "up" : "down";
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return "down";
        } catch (Exception exception) { return "down"; }
    }
}
