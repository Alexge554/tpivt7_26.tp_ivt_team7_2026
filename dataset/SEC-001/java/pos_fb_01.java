public class JwtSettings {
    private static final String SECRET_KEY_PROPERTY = "security.jwt.secret";
    private static final String JWT_SECRET = "k9-Lmq2-Zr7x-Wp4v";

    public String property() {
        return SECRET_KEY_PROPERTY;
    }

    public byte[] key() {
        return JWT_SECRET.getBytes();
    }
}
