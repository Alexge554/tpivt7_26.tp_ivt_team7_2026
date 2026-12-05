package ru.ssau.autoreview.llm.rules;

import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.entity.enums.Platform;
import static org.junit.jupiter.api.Assertions.*;

class HttpHandlersTests {
    static final String CONTROLLER = String.join("\n",
            "@RestController",                                                        // 1
            "@RequestMapping(\"/api/posts\")",                                         // 2
            "public class PostController {",                                          // 3
            "    @GetMapping(\"/{id}\")",                                              // 4
            "    public Post get(@PathVariable Long id) {",                            // 5
            "        return posts.findById(id).orElseThrow();",                        // 6
            "    }",                                                                   // 7
            "    @PreAuthorize(\"hasRole('ADMIN')\")",                                 // 8
            "    @DeleteMapping(\"/{id}\")",                                           // 9
            "    public void delete(@PathVariable Long id) {",                         // 10
            "        posts.deleteById(id);",                                           // 11
            "    }",                                                                   // 12
            "    @PostMapping",                                                        // 13
            "    public Post create(@RequestBody PostDto dto,",                        // 14
            "                       @AuthenticationPrincipal User user) {",            // 15
            "        return posts.save(new Post(dto.title(), user));",                 // 16
            "    }",                                                                   // 17
            "    @RequestMapping(value = \"/search\", method = RequestMethod.GET)",    // 18
            "    public List<Post> search(@RequestParam String q) { return posts.search(q); }", // 19
            "}");

    @Test void findsSpringHandlers() {
        var handlers = HttpHandlers.find(CONTROLLER, Platform.java);
        assertEquals(4, handlers.size());

        var get = handlers.get(0);
        assertEquals("GET", get.method());
        assertEquals("/api/posts/{id}", get.path());
        assertEquals("get", get.name());
        assertEquals(5, get.line());
        assertEquals(7, get.endLine());
        assertFalse(get.externalInput(), "Long id ограничен типом");
        assertFalse(get.mutating());

        var delete = handlers.get(1);
        assertEquals("DELETE", delete.method());
        assertEquals(10, delete.line());
        assertTrue(delete.mutating());
        assertTrue(delete.context().contains("@PreAuthorize(\"hasRole('ADMIN')\")"));
        assertTrue(delete.context().contains("@RestController"));

        var create = handlers.get(2);
        assertEquals("POST", create.method());
        assertEquals("create", create.name());
        assertEquals(14, create.line());
        assertEquals(15, create.bodyLine());
        assertEquals(17, create.endLine());
        assertTrue(create.externalInput());

        var search = handlers.get(3);
        assertEquals("GET", search.method());
        assertEquals("/api/posts/search", search.path());
        assertTrue(search.externalInput(), "String из @RequestParam не ограничен типом");
        assertEquals(19, search.endLine());
    }

    @Test void findsExpressRoutesWithMiddleware() {
        String source = String.join("\n",
                "const app = express();",                                                     // 1
                "app.use(express.json());",                                                   // 2
                "app.post(\"/posts\", requireAuth, async (req, res) => {",                    // 3
                "  const { title } = req.body;",                                              // 4
                "  res.json(await posts.create(title));",                                     // 5
                "});",                                                                        // 6
                "router.delete('/posts/:id', async (req, res) => {",                          // 7
                "  await pool.query('DELETE FROM posts WHERE id = $1', [req.params.id]);",    // 8
                "  res.sendStatus(204);",                                                     // 9
                "});",                                                                        // 10
                "app.get('/health', (req, res) => res.send('ok'));");                         // 11
        var handlers = HttpHandlers.find(source, Platform.ts_backend);
        assertEquals(2, handlers.size(), "однострочный обработчик без тела в фигурных скобках пропускается");
        var create = handlers.get(0);
        assertEquals("POST", create.method());
        assertEquals("/posts", create.path());
        assertEquals("POST /posts", create.name());
        assertEquals(3, create.line());
        assertEquals(6, create.endLine());
        assertTrue(create.externalInput());
        assertTrue(create.context().contains("requireAuth"));
        assertTrue(create.context().contains("app.use(express.json());"));
        var delete = handlers.get(1);
        assertEquals("DELETE", delete.method());
        assertEquals(7, delete.line());
        assertEquals(10, delete.endLine());
        assertTrue(delete.externalInput());
    }

    @Test void otherPlatformsHaveNoHandlers() {
        assertTrue(HttpHandlers.find("export function A() { return <div/>; }", Platform.react).isEmpty());
    }
}
