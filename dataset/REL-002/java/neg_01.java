package app.posts;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class PostController {
    private final PostService postService;

    public PostController(PostService postService) {
        this.postService = postService;
    }

    @PostMapping("/posts")
    public Post create(@Valid @RequestBody CreatePostDto dto) {
        return postService.create(dto.title(), dto.body());
    }
}

record CreatePostDto(@NotBlank @Size(max = 200) String title, @NotBlank @Size(max = 10000) String body) {}
