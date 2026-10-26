package ru.ssau.autoreview.github;

import java.io.ByteArrayOutputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.security.interfaces.RSAPrivateCrtKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class GithubAppAuthenticationTests {
    private static KeyPair pair;
    @TempDir Path temporary;
    private final ObjectMapper mapper = new ObjectMapper();

    @BeforeAll
    static void key() throws Exception {
        var generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        pair = generator.generateKeyPair();
    }

    @Test
    void signsPkcs8KeyAsRs256WithShortLivedClaims() throws Exception {
        verify(new GithubAppAuthentication(properties(pem("PRIVATE KEY", pair.getPrivate().getEncoded()), ""), mapper).jwt());
    }

    @Test
    void acceptsGithubPkcs1PemFromFile() throws Exception {
        var rsa = (RSAPrivateCrtKey) pair.getPrivate();
        var integers = new java.math.BigInteger[] {java.math.BigInteger.ZERO, rsa.getModulus(), rsa.getPublicExponent(),
                rsa.getPrivateExponent(), rsa.getPrimeP(), rsa.getPrimeQ(), rsa.getPrimeExponentP(),
                rsa.getPrimeExponentQ(), rsa.getCrtCoefficient()};
        var body = new ByteArrayOutputStream();
        for (var number : integers) body.writeBytes(der(2, number.toByteArray()));
        Path key = temporary.resolve("app.pem");
        Files.writeString(key, pem("RSA PRIVATE KEY", der(0x30, body.toByteArray())));
        verify(new GithubAppAuthentication(properties("", key.toString()), mapper).jwt());
    }

    @Test
    void missingCredentialsProduceSafeGatewayError() {
        var error = assertThrows(GithubException.class,
                () -> new GithubAppAuthentication(properties("not a private key", ""), mapper).jwt());
        assertEquals("github_unavailable", error.code());
        assertFalse(error.getMessage().contains("private key"));
    }

    private void verify(String jwt) throws Exception {
        String[] parts = jwt.split("\\.");
        assertEquals(3, parts.length);
        var header = mapper.readTree(Base64.getUrlDecoder().decode(parts[0]));
        var payload = mapper.readTree(Base64.getUrlDecoder().decode(parts[1]));
        assertEquals("RS256", header.path("alg").asText());
        assertEquals("123", payload.path("iss").asText());
        long now = Instant.now().getEpochSecond();
        assertTrue(payload.path("iat").asLong() <= now);
        assertTrue(payload.path("exp").asLong() > now);
        assertTrue(payload.path("exp").asLong() <= now + 600);
        var verifier = Signature.getInstance("SHA256withRSA");
        verifier.initVerify(pair.getPublic());
        verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
        assertTrue(verifier.verify(Base64.getUrlDecoder().decode(parts[2])));
    }

    private static GithubProperties properties(String key, String path) {
        return new GithubProperties("123", key, path, URI.create("https://api.github.com"),
                Duration.ofSeconds(5), Duration.ofSeconds(30));
    }
    private static String pem(String label, byte[] value) {
        return "-----BEGIN " + label + "-----\n" + Base64.getMimeEncoder().encodeToString(value)
                + "\n-----END " + label + "-----";
    }
    private static byte[] der(int tag, byte[] value) {
        var bytes = new ByteArrayOutputStream();
        bytes.write(tag);
        if (value.length < 128) bytes.write(value.length);
        else {
            bytes.write(0x82);
            bytes.write(value.length >>> 8);
            bytes.write(value.length & 0xff);
        }
        bytes.writeBytes(value);
        return bytes.toByteArray();
    }
}
