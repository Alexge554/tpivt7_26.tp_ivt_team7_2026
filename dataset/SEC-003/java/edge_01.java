package app.notes;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class NoteController {
    private final NoteRepository notes;

    public NoteController(NoteRepository notes) {
        this.notes = notes;
    }

    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/notes/{id}")
    public void delete(@PathVariable Long id) {
        notes.deleteById(id);
    }
}
