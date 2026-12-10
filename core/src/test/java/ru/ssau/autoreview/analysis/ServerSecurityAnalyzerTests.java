package ru.ssau.autoreview.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

/** Примеры S2-1 … S10-8 со страницы «Требования к правилам безопасности SEC-002-006-007-008-010» (#36). */
class ServerSecurityAnalyzerTests {
    static final Set<String> RULES = Set.of("SEC-002", "SEC-006", "SEC-007", "SEC-008", "SEC-010");

    record Expected(String rule, Severity severity, int lineStart, int lineEnd) {}
    record Example(String id, Platform platform, String file, String code, Expected expected) {}

    static final List<Example> EXAMPLES = List.of(
            new Example("S2-1", Platform.java, "src/Example.java",
                    "@GetMapping(\"/users\")\npublic User find(@RequestParam String email) throws SQLException {\n    String sql = \"SELECT * FROM users WHERE email = '\" + email + \"'\";\n    ResultSet rs = statement.executeQuery(sql); // ⚠ SEC-002\n    return map(rs);\n}\n",
                    new Expected("SEC-002", Severity.CRITICAL, 4, 4)),
            new Example("S2-2", Platform.java, "src/Example.java",
                    "List<Order> byStatus(String status) {\n    return em.createQuery(\"select o from Order o where o.status = '\" + status + \"'\", Order.class) // ⚠ SEC-002\n             .getResultList();\n}\n",
                    new Expected("SEC-002", Severity.HIGH, 2, 2)),
            new Example("S2-3", Platform.java, "src/Example.java",
                    "int deleteOld(String table, String date) {\n    return jdbcTemplate.update(String.format(\"DELETE FROM %s WHERE created < '%s'\", table, date)); // ⚠ SEC-002\n}\n",
                    new Expected("SEC-002", Severity.HIGH, 2, 2)),
            new Example("S2-4", Platform.ts_backend, "src/example.ts",
                    "app.get(\"/users\", async (req, res) => {\n  const email = req.query.email;\n  const { rows } = await pool.query(`SELECT * FROM users WHERE email = '${email}'`); // ⚠ SEC-002\n  res.json(rows);\n});\n",
                    new Expected("SEC-002", Severity.CRITICAL, 3, 3)),
            new Example("S2-5", Platform.java, "src/Example.java",
                    "PreparedStatement ps = conn.prepareStatement(\"SELECT * FROM users WHERE email = ?\");\nps.setString(1, email);\nResultSet rs = ps.executeQuery();\n",
                    null),
            new Example("S2-6", Platform.ts_backend, "src/example.ts",
                    "const { rows } = await pool.query(\"SELECT * FROM users WHERE email = $1\", [email]);\n",
                    null),
            new Example("S2-7", Platform.java, "src/Example.java",
                    "private static final String TABLE = \"users\";\nList<User> all() {\n    return jdbcTemplate.query(\"SELECT * FROM \" + TABLE, mapper);\n}\n",
                    null),
            new Example("S2-8", Platform.java, "src/Example.java",
                    "List<User> page(int limit) {\n    return jdbcTemplate.query(\"SELECT * FROM users LIMIT \" + limit, mapper);\n}\n",
                    null),
            new Example("S2-9", Platform.java, "src/Example.java",
                    "executor.execute(() -> sendMail(user + \" registered\"));\n",
                    null),
            new Example("S6-1", Platform.java, "src/Example.java",
                    "@PostMapping(\"/ping\")\npublic String ping(@RequestParam String host) throws IOException {\n    Process p = new ProcessBuilder(\"sh\", \"-c\", \"ping -c 1 \" + host).start(); // ⚠ SEC-006\n    return read(p);\n}\n",
                    new Expected("SEC-006", Severity.CRITICAL, 3, 3)),
            new Example("S6-2", Platform.java, "src/Example.java",
                    "void archive(String name) throws IOException {\n    Runtime.getRuntime().exec(\"tar -czf backup.tgz \" + name); // ⚠ SEC-006\n}\n",
                    new Expected("SEC-006", Severity.MEDIUM, 2, 2)),
            new Example("S6-3", Platform.ts_backend, "src/example.ts",
                    "import { exec } from \"node:child_process\";\n\nexport function convert(file: string) {\n  exec(`convert ${file} out.png`, (err) => log(err)); // ⚠ SEC-006\n}\n",
                    new Expected("SEC-006", Severity.HIGH, 4, 4)),
            new Example("S6-4", Platform.ts_backend, "src/example.ts",
                    "const { spawn } = require(\"child_process\");\napp.post(\"/grep\", (req, res) => {\n  spawn(\"grep\", [req.body.pattern, \"app.log\"], { shell: true }).stdout.pipe(res); // ⚠ SEC-006\n});\n",
                    new Expected("SEC-006", Severity.CRITICAL, 3, 3)),
            new Example("S6-5", Platform.java, "src/Example.java",
                    "new ProcessBuilder(\"ping\", \"-c\", \"1\", host).start();\n",
                    null),
            new Example("S6-6", Platform.ts_backend, "src/example.ts",
                    "import { execFile } from \"child_process\";\nexecFile(\"git\", [\"log\", \"--oneline\", branch], onDone);\n",
                    null),
            new Example("S6-7", Platform.ts_backend, "src/example.ts",
                    "const match = /order-(\\d+)/.exec(`${prefix}-${id}`);\n",
                    null),
            new Example("S6-8", Platform.java, "src/Example.java",
                    "new ProcessBuilder(\"sh\", \"-c\", \"ls -la /var/log\").start();\n",
                    null),
            new Example("S7-1", Platform.java, "src/Example.java",
                    "@GetMapping(\"/files/{name}\")\npublic byte[] download(@PathVariable String name) throws IOException {\n    Path file = Paths.get(UPLOAD_DIR, name); // ⚠ SEC-007\n    return Files.readAllBytes(file);\n}\n",
                    new Expected("SEC-007", Severity.HIGH, 3, 3)),
            new Example("S7-2", Platform.ts_backend, "src/example.ts",
                    "app.get(\"/files/:name\", (req, res) => {\n  const file = path.join(UPLOAD_DIR, req.params.name);\n  fs.createReadStream(file).pipe(res); // ⚠ SEC-007\n});\n",
                    new Expected("SEC-007", Severity.HIGH, 3, 3)),
            new Example("S7-3", Platform.java, "src/Example.java",
                    "void save(MultipartFile upload) throws IOException {\n    upload.transferTo(new File(uploadDir, upload.getOriginalFilename())); // ⚠ SEC-007\n}\n",
                    new Expected("SEC-007", Severity.HIGH, 2, 2)),
            new Example("S7-4", Platform.java, "src/Example.java",
                    "@GetMapping(\"/files/{name}\")\npublic byte[] download(@PathVariable String name) throws IOException {\n    Path file = base.resolve(name).normalize();\n    if (!file.startsWith(base)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);\n    return Files.readAllBytes(file);\n}\n",
                    null),
            new Example("S7-5", Platform.ts_backend, "src/example.ts",
                    "app.get(\"/files/:name\", (req, res) => {\n  res.sendFile(path.join(UPLOAD_DIR, path.basename(req.params.name)));\n});\n",
                    null),
            new Example("S7-6", Platform.ts_backend, "src/example.ts",
                    "app.get(\"/files/:name\", (req, res) => res.sendFile(req.params.name, { root: UPLOAD_DIR }));\n",
                    null),
            new Example("S7-7", Platform.java, "src/Example.java",
                    "byte[] load(String reportName) throws IOException {\n    return Files.readAllBytes(Path.of(reportsDir, reportName + \".pdf\"));\n}\n",
                    null),
            new Example("S8-1", Platform.java, "src/Example.java",
                    "@PostMapping(\"/import\")\npublic void importData(HttpServletRequest request) throws Exception {\n    ObjectInputStream in = new ObjectInputStream(request.getInputStream());\n    Settings s = (Settings) in.readObject(); // ⚠ SEC-008\n    apply(s);\n}\n",
                    new Expected("SEC-008", Severity.HIGH, 4, 4)),
            new Example("S8-2", Platform.java, "src/Example.java",
                    "try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(\"cache.bin\"))) {\n    return (Map<String, Object>) in.readObject(); // ⚠ SEC-008\n}\n",
                    new Expected("SEC-008", Severity.MEDIUM, 2, 2)),
            new Example("S8-3", Platform.java, "src/Example.java",
                    "ObjectMapper mapper = new ObjectMapper();\nmapper.enableDefaultTyping(); // ⚠ SEC-008\n",
                    new Expected("SEC-008", Severity.HIGH, 2, 2)),
            new Example("S8-4", Platform.java, "src/Example.java",
                    "try (XMLDecoder decoder = new XMLDecoder(upload.getInputStream())) { // ⚠ SEC-008\n    return decoder.readObject();\n}\n",
                    new Expected("SEC-008", Severity.HIGH, 1, 1)),
            new Example("S8-5", Platform.java, "src/Example.java",
                    "ObjectInputStream in = new ObjectInputStream(socket.getInputStream());\nin.setObjectInputFilter(ObjectInputFilter.Config.createFilter(\"com.example.dto.*;!*\"));\nMessage m = (Message) in.readObject();\n",
                    null),
            new Example("S8-6", Platform.java, "src/Example.java",
                    "PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()\n        .allowIfSubType(\"com.example.events.\")\n        .build();\nmapper.activateDefaultTyping(ptv, ObjectMapper.DefaultTyping.NON_FINAL);\n",
                    null),
            new Example("S8-7", Platform.java, "src/Example.java",
                    "mapper.activateDefaultTyping(typeValidator, ObjectMapper.DefaultTyping.NON_FINAL); // ⚠ SEC-008\n",
                    new Expected("SEC-008", Severity.MEDIUM, 1, 1)),
            new Example("S10-1", Platform.java, "src/Example.java",
                    "@Override\npublic void addCorsMappings(CorsRegistry registry) {\n    registry.addMapping(\"/**\")\n            .allowedOriginPatterns(\"*\") // ⚠ SEC-010\n            .allowCredentials(true);\n}\n",
                    new Expected("SEC-010", Severity.HIGH, 4, 5)),
            new Example("S10-2", Platform.ts_backend, "src/example.ts",
                    "app.use(cors({\n  origin: true, // ⚠ SEC-010\n  credentials: true,\n}));\n",
                    new Expected("SEC-010", Severity.HIGH, 2, 3)),
            new Example("S10-3", Platform.ts_backend, "src/example.ts",
                    "app.use((req, res, next) => {\n  res.setHeader(\"Access-Control-Allow-Origin\", req.headers.origin ?? \"\"); // ⚠ SEC-010\n  res.setHeader(\"Access-Control-Allow-Credentials\", \"true\");\n  next();\n});\n",
                    new Expected("SEC-010", Severity.HIGH, 2, 3)),
            new Example("S10-4", Platform.java, "src/Example.java",
                    "@CrossOrigin(origins = \"*\", allowCredentials = \"true\") // ⚠ SEC-010\n@RestController\npublic class PublicController { }\n",
                    new Expected("SEC-010", Severity.LOW, 1, 1)),
            new Example("S10-5", Platform.ts_backend, "src/example.ts",
                    "app.use(cors()); // ⚠ SEC-010\n",
                    new Expected("SEC-010", Severity.LOW, 1, 1)),
            new Example("S10-6", Platform.java, "src/Example.java",
                    "registry.addMapping(\"/api/**\")\n        .allowedOrigins(\"https://autoreview.example.ru\")\n        .allowCredentials(true);\n",
                    null),
            new Example("S10-7", Platform.ts_backend, "src/example.ts",
                    "app.use(cors({ origin: process.env.CORS_ORIGIN, credentials: true }));\n",
                    null),
            new Example("S10-8", Platform.ts_backend, "src/example.ts",
                    "app.use(cors({\n  origin: (origin, cb) => cb(null, allowedOrigins.includes(origin)),\n  credentials: true,\n}));\n",
                    null));

    static List<SecurityFinding> analyze(String file, String code, Platform platform) {
        return new SecurityAnalyzer(file, code, platform, SecurityAnalyzer.SUPPORTED_RULES).analyze();
    }

    static Example example(String id) {
        return EXAMPLES.stream().filter(e -> e.id().equals(id)).findFirst().orElseThrow();
    }

    static SecurityFinding first(String id) {
        var example = example(id);
        return analyze(example.file(), example.code(), example.platform()).getFirst();
    }

    @Test void specificationExamples() {
        var failures = new ArrayList<String>();
        for (Example example : EXAMPLES) {
            var found = analyze(example.file(), example.code(), example.platform()).stream()
                    .map(f -> new Expected(f.ruleId(), f.severity(), f.lineStart(), f.lineEnd())).toList();
            var expected = example.expected() == null ? List.<Expected>of() : List.of(example.expected());
            if (!found.equals(expected)) failures.add(example.id() + ": ожидалось " + expected + ", найдено " + found);
        }
        assertTrue(failures.isEmpty(), String.join("\n", failures));
    }

    @Test void findingFormatAndMessages() {
        var sql = first("S2-1");
        assertEquals("Security", sql.category());
        assertEquals(1.0, sql.confidence());
        assertEquals(null, sql.verified());
        assertEquals(null, sql.suggestedFix());
        assertEquals("SQL-запрос собран в строке 3 с подстановкой email и выполняется через statement.executeQuery(...). "
                + "Значение email получено из HTTP-запроса (@RequestParam email).", sql.message());
        assertTrue(sql.recommendation().startsWith("Используйте параметризованный запрос"));
        assertEquals("SQL-запрос собран из строки с подстановкой status и выполняется через em.createQuery(...).",
                first("S2-2").message());
        assertTrue(first("S6-1").message().startsWith("Команда запускается через оболочку sh -c, в строку команды подставляется host."));
        assertTrue(first("S6-2").message().startsWith("Runtime.exec получает команду одной строкой с подстановкой name"));
        assertTrue(first("S7-1").message().startsWith("Путь к файлу строится из name, полученного из HTTP-запроса (@PathVariable name)"));
        assertTrue(first("S8-1").message().startsWith("Объект читается через ObjectInputStream из request.getInputStream() без ObjectInputFilter."));
        assertTrue(first("S8-2").message().contains("Источник потока не определён"));
        assertTrue(first("S8-3").message().contains("(enableDefaultTyping)"));
        assertTrue(first("S8-4").message().startsWith("XML разбирается через XMLDecoder"));
        assertEquals("CORS разрешает запросы с любого сайта (allowedOriginPatterns(\"*\")) и передачу cookie (allowCredentials(true)). "
                + "Любая страница в интернете сможет выполнять запросы от имени вошедшего пользователя и читать ответы.",
                first("S10-1").message());
        assertTrue(first("S10-4").message().startsWith("CORS сочетает * с credentials."));
        assertTrue(first("S10-5").message().startsWith("CORS разрешает запросы с любого origin."));
    }

    @Test void testFilesAndOtherPlatformsAreSkipped() {
        var example = example("S2-1");
        assertTrue(analyze("src/test/java/UsersTest.java", example.code(), Platform.java).isEmpty());
        assertTrue(analyze("src/UsersTest.java", example.code(), Platform.java).isEmpty());
        String node = example("S2-4").code();
        assertTrue(analyze("src/users.spec.ts", node, Platform.ts_backend).isEmpty());
        assertTrue(analyze("src/users.ts", node, Platform.react).isEmpty(), "серверные правила не для фронтенда");
        assertTrue(analyze("src/a.ts", "const o = await readObject(new ObjectInputStream(req));", Platform.ts_backend).isEmpty(),
                "SEC-008 только для Java");
    }

    @Test void disabledRulesProduceNoFindings() {
        for (Example example : EXAMPLES) {
            if (example.expected() == null) continue;
            var others = new java.util.HashSet<>(SecurityAnalyzer.SUPPORTED_RULES);
            others.remove(example.expected().rule());
            var found = new SecurityAnalyzer(example.file(), example.code(), example.platform(), others).analyze();
            assertTrue(found.stream().noneMatch(f -> f.ruleId().equals(example.expected().rule())), example.id());
        }
        assertEquals(List.of("SEC-002"), new SecurityAnalyzer("src/Example.java", example("S2-1").code(), Platform.java,
                Set.of("SEC-002")).analyze().stream().map(SecurityFinding::ruleId).toList());
    }

    @Test void suppressionCommentMarksFinding() {
        String code = "void run(@RequestParam String host) throws Exception {\n"
                + "    // reviewer-ignore: SEC-006 host проверен по списку выше\n"
                + "    new ProcessBuilder(\"sh\", \"-c\", \"ping \" + host).start();\n}";
        assertTrue(analyze("src/Ping.java", code, Platform.java).getFirst().suppressed());
        assertFalse(analyze("src/Ping.java", code.replace("reviewer-ignore: SEC-006", "note:"), Platform.java).getFirst().suppressed());
    }

    @Test void additionalPatterns() {
        // StringBuilder в Java и += в TS: замечание на вызов, строка сборки в сообщении
        var builder = analyze("src/A.java", "List<User> find(@RequestParam String name) {\n"
                + "    StringBuilder sql = new StringBuilder(\"SELECT * FROM users WHERE name = '\");\n"
                + "    sql.append(name).append(\"'\");\n    return jdbcTemplate.query(sql.toString(), mapper);\n}", Platform.java);
        assertEquals(List.of("SEC-002:4:CRITICAL"), builder.stream().map(f -> f.ruleId() + ":" + f.lineStart() + ":" + f.severity()).toList());
        // Константы класса не считаются подстановкой
        assertTrue(analyze("src/B.java", "class B {\n  private static final String TABLE = \"users\";\n"
                + "  void f() { statement.executeQuery(\"SELECT * FROM \" + TABLE); }\n}", Platform.java).isEmpty());
        // promisify(exec) и cmd /c
        var promisified = analyze("src/c.ts", "import { exec } from \"child_process\";\nconst run = promisify(exec);\n"
                + "app.post(\"/x\", async (req, res) => {\n  await run(`zip ${req.body.name}`);\n});", Platform.ts_backend);
        assertEquals(List.of("SEC-006:4:CRITICAL"), promisified.stream().map(f -> f.ruleId() + ":" + f.lineStart() + ":" + f.severity()).toList());
        var cmd = analyze("src/D.java", "void f(String dir) throws Exception {\n"
                + "    new ProcessBuilder(List.of(\"cmd\", \"/c\", \"dir \" + dir)).start();\n}", Platform.java);
        assertEquals(List.of("SEC-006:2:HIGH"), cmd.stream().map(f -> f.ruleId() + ":" + f.lineStart() + ":" + f.severity()).toList());
        // XStream без белого списка и с ним
        assertEquals(1, analyze("src/E.java", "Object o = xstream.fromXML(body);", Platform.java).size());
        assertTrue(analyze("src/E.java", "xstream.allowTypes(new Class[] {Order.class});\nObject o = xstream.fromXML(body);",
                Platform.java).isEmpty());
        // CorsConfiguration через сеттеры
        var config = analyze("src/F.java", "CorsConfiguration config = new CorsConfiguration();\n"
                + "config.addAllowedOriginPattern(\"*\");\nconfig.setAllowCredentials(true);", Platform.java);
        assertEquals(List.of("SEC-010:2:3:HIGH"),
                config.stream().map(f -> f.ruleId() + ":" + f.lineStart() + ":" + f.lineEnd() + ":" + f.severity()).toList());
    }
}
