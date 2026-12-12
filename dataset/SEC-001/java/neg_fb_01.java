import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class MailSettings {
    private static final String PASSWORD_PARAM = "password";
    private static final String SECRET_KEY_PROPERTY = "mail.smtp.secret";

    @Value("${mail.smtp.password}")
    private String password;

    public String describe() {
        return PASSWORD_PARAM + " from " + SECRET_KEY_PROPERTY;
    }
}
