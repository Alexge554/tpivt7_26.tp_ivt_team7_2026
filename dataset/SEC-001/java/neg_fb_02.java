import java.util.Map;

public class DatasourceTemplate {
    private final String password = "${DB_PASSWORD}";
    private final String apiToken = "{{ PAYMENT_API_TOKEN }}";

    public Map<String, String> render(Map<String, String> env) {
        return Map.of("password", env.getOrDefault("DB_PASSWORD", password), "token", apiToken);
    }
}
