package ru.ssau.autoreview.github;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("autoreview.github")
public record GithubProperties(
        @DefaultValue("") String appId,
        @DefaultValue("") String privateKey,
        @DefaultValue("") String privateKeyPath,
        @DefaultValue("https://api.github.com") URI apiBaseUrl,
        @DefaultValue("5s") Duration requestTimeout,
        @DefaultValue("30s") Duration operationTimeout) {
    public GithubProperties {
        if (requestTimeout.isNegative() || requestTimeout.isZero()
                || operationTimeout.isNegative() || operationTimeout.isZero()) {
            throw new IllegalArgumentException("GitHub timeouts must be positive");
        }
        if (apiBaseUrl.getHost() == null || apiBaseUrl.getUserInfo() != null
                || apiBaseUrl.getQuery() != null || apiBaseUrl.getFragment() != null
                || !("https".equals(apiBaseUrl.getScheme())
                || ("http".equals(apiBaseUrl.getScheme()) && "127.0.0.1".equals(apiBaseUrl.getHost())))) {
            throw new IllegalArgumentException("GitHub API must use HTTPS (loopback HTTP is allowed for tests)");
        }
    }
}
