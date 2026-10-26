package ru.ssau.autoreview.service;

import java.net.InetSocketAddress;
import java.sql.Connection;
import javax.sql.DataSource;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DependencyHealthServiceTests {
    @Test
    void databaseFailureCannotReportHealthy() throws Exception {
        DataSource source = mock(DataSource.class);
        when(source.getConnection()).thenThrow(new java.sql.SQLException("offline"));
        var result = new DependencyHealthService(source, "postgresql", "").check();
        assertEquals("unavailable", result.get("status"));
        assertEquals("down", ((java.util.Map<?, ?>)result.get("components")).get("database"));
    }

    @Test
    void readinessRequiresSuccessfulDependencyChecks() throws Exception {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        when(source.getConnection()).thenReturn(connection);
        when(connection.isValid(2)).thenReturn(true);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/health", exchange -> {
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/health";
            assertEquals("ok", new DependencyHealthService(source, "postgresql", url).check().get("status"));
            assertEquals("unavailable", new DependencyHealthService(source, "", url).check().get("status"));
        } finally { server.stop(0); }
        verify(connection, times(2)).close();
    }
}
