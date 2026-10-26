package ru.ssau.autoreview.github;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.io.ByteArrayOutputStream;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

@Component
public class GithubAppAuthentication {
    private final GithubProperties properties;
    private final ObjectMapper mapper;
    private volatile PrivateKey key;

    public GithubAppAuthentication(GithubProperties properties, ObjectMapper mapper) {
        this.properties = properties;
        this.mapper = mapper;
    }

    public String jwt() {
        if (properties.appId().isBlank()) throw GithubException.unavailable();
        try {
            long now = Instant.now().getEpochSecond();
            Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
            String header = encoder.encodeToString("{\"alg\":\"RS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));
            String payload = encoder.encodeToString(mapper.writeValueAsBytes(
                    Map.of("iss", properties.appId(), "iat", now - 60, "exp", now + 540)));
            String unsigned = header + "." + payload;
            Signature signer = Signature.getInstance("SHA256withRSA");
            signer.initSign(privateKey());
            signer.update(unsigned.getBytes(StandardCharsets.US_ASCII));
            return unsigned + "." + encoder.encodeToString(signer.sign());
        } catch (Exception exception) {
            // Do not expose key material, paths or upstream response bodies in API errors.
            throw GithubException.unavailable();
        }
    }

    private synchronized PrivateKey privateKey() throws Exception {
        if (key != null) return key;
        String pem = properties.privateKey();
        if (pem.isBlank() && !properties.privateKeyPath().isBlank()) {
            pem = Files.readString(Path.of(properties.privateKeyPath()), StandardCharsets.UTF_8);
        }
        boolean pkcs1 = pem.contains("-----BEGIN RSA PRIVATE KEY-----");
        if (!pkcs1 && !pem.contains("-----BEGIN PRIVATE KEY-----")) throw GithubException.unavailable();
        byte[] der = Base64.getDecoder().decode(pem.replaceAll("-----[A-Z ]+-----", "").replaceAll("\\s", ""));
        if (pkcs1) {
            // GitHub exports PKCS#1; the JDK KeyFactory consumes the PKCS#8 wrapper.
            byte[] algorithm = {0x30, 0x0d, 0x06, 0x09, 0x2a, (byte)0x86, 0x48, (byte)0x86,
                    (byte)0xf7, 0x0d, 0x01, 0x01, 0x01, 0x05, 0x00};
            var content = new ByteArrayOutputStream();
            content.write(new byte[] {0x02, 0x01, 0x00});
            content.write(algorithm);
            content.write(der(0x04, der));
            der = der(0x30, content.toByteArray());
        }
        key = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        return key;
    }

    private static byte[] der(int tag, byte[] value) {
        var output = new ByteArrayOutputStream();
        output.write(tag);
        int length = value.length;
        if (length < 128) output.write(length);
        else {
            int bytes = (32 - Integer.numberOfLeadingZeros(length) + 7) / 8;
            output.write(0x80 | bytes);
            for (int shift = (bytes - 1) * 8; shift >= 0; shift -= 8) output.write(length >>> shift & 0xff);
        }
        output.writeBytes(value);
        return output.toByteArray();
    }
}
