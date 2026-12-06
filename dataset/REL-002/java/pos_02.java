package app.users;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class InviteController {
    private final InviteService invites;

    public InviteController(InviteService invites) {
        this.invites = invites;
    }

    @PostMapping("/invites")
    public void invite(@RequestParam String email, @RequestParam String role) {
        invites.send(email, Role.valueOf(role));
    }
}
