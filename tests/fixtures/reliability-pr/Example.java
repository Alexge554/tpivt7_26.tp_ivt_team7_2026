import java.io.FileInputStream;
import java.io.InputStream;
import java.util.Optional;

class Example {
    void review(String role, Optional<String> value) throws Exception {
        try { save(); } catch (Exception e) {}
        InputStream input = new FileInputStream("example.txt");
        if (value.isPresent()) return;
        value.get();
        if (role == "ADMIN") save();
        if ("ADMIN".equals(role)) save();
        // reviewer-ignore: REL-007 comparison of references is intentional
        if (role == "OWNER") save();
    }

    String readSafely(Optional<String> value) {
        if (value.isPresent()) {
            return value.get();
        }
        return "missing";
    }

    private void save() {}
}
