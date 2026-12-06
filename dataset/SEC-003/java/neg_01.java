package app.posts;

import java.security.Principal;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PostController {
    private final PostRepository postRepository;

    public PostController(PostRepository postRepository) {
        this.postRepository = postRepository;
    }

    @DeleteMapping("/posts/{id}")
    public void deletePost(@PathVariable Long id, Principal principal) {
        Post post = postRepository.findById(id).orElseThrow();
        if (!post.getAuthor().getUsername().equals(principal.getName())) {
            throw new AccessDeniedException("Not the owner");
        }
        postRepository.delete(post);
    }
}
