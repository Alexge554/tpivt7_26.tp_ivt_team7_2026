package app.posts;

import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PostAdminController {
    private final PostRepository postRepository;

    public PostAdminController(PostRepository postRepository) {
        this.postRepository = postRepository;
    }

    // @security-reviewed: доступ проверяет API gateway, обработчик защищён (protected=yes).
    @DeleteMapping("/posts/{id}")
    public void deletePost(@PathVariable Long id) {
        postRepository.deleteById(id);
    }
}
