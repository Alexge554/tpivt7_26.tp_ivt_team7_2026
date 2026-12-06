package app.users;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class UserAdminController {
    private final UserRepository users;

    public UserAdminController(UserRepository users) {
        this.users = users;
    }

    @PreAuthorize("hasRole('ADMIN')")
    @DeleteMapping("/admin/users/{id}")
    public void delete(@PathVariable Long id) {
        users.deleteById(id);
    }
}
