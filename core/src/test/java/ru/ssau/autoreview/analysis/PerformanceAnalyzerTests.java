package ru.ssau.autoreview.analysis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

/** Примеры P1-1 … P6-5 со страницы «Требования к правилам производительности PERF» (#46). */
class PerformanceAnalyzerTests {
    record Expected(String rule, Severity severity, int lineStart, int lineEnd) {}
    record Example(String id, String rule, Platform platform, String file, String code, Expected expected) {}

    static final List<Example> EXAMPLES = List.of(
            new Example("P1-1", "PERF-001", Platform.java, "src/Example.java",
                    "for (Long userId : userIds) {\n    User user = userRepository.findById(userId).orElseThrow(); // ⚠ PERF-001\n    names.add(user.getName());\n}\n",
                    new Expected("PERF-001", Severity.MEDIUM, 2, 2)),
            new Example("P1-2", "PERF-001", Platform.ts_backend, "src/Example.ts",
                    "for (const id of userIds) {\n  const { rows } = await pool.query(\"SELECT name FROM users WHERE id = $1\", [id]); // ⚠ PERF-001\n  names.push(rows[0].name);\n}\n",
                    new Expected("PERF-001", Severity.MEDIUM, 2, 2)),
            new Example("P1-3", "PERF-001", Platform.java, "src/Example.java",
                    "for (Order order : orders) {\n    Settings s = settingsRepository.findByCode(\"DEFAULT\"); // ⚠ PERF-001\n    order.applyLimits(s);\n}\n",
                    new Expected("PERF-001", Severity.LOW, 2, 2)),
            new Example("P1-4", "PERF-001", Platform.ts_backend, "src/Example.ts",
                    "const users = await Promise.all(\n  ids.map((id) => pool.query(\"SELECT * FROM users WHERE id = $1\", [id])), // ⚠ PERF-001\n);\n",
                    new Expected("PERF-001", Severity.MEDIUM, 2, 2)),
            new Example("P1-5", "PERF-001", Platform.java, "src/Example.java",
                    "List<User> users = userRepository.findAllById(userIds);\nusers.forEach(u -> names.add(u.getName()));\n",
                    null),
            new Example("P1-6", "PERF-001", Platform.java, "src/Example.java",
                    "int page = 0;\nPage<Order> batch;\ndo {\n    batch = orderRepository.findByStatus(Status.NEW, PageRequest.of(page++, 500));\n    process(batch.getContent());\n} while (batch.hasNext());\n",
                    null),
            new Example("P1-7", "PERF-001", Platform.java, "src/Example.java",
                    "return userId.map(id -> userRepository.findById(id)).orElse(Optional.empty());\n",
                    null),
            new Example("P1-8", "PERF-001", Platform.java, "src/Example.java",
                    "for (int i = 0; i < 3; i++) {\n    stats.add(statsRepository.countByLevel(i));\n}\n",
                    null),
            new Example("P2-1", "PERF-002", Platform.java, "src/Example.java",
                    "@GetMapping(\"/users/{id}\")\npublic Mono<User> get(@PathVariable Long id) {\n    User user = userClient.fetchUser(id).block(); // ⚠ PERF-002\n    return Mono.just(user);\n}\n",
                    new Expected("PERF-002", Severity.MEDIUM, 3, 3)),
            new Example("P2-2", "PERF-002", Platform.ts_backend, "src/Example.ts",
                    "app.get(\"/report\", async (req, res) => {\n  const data = fs.readFileSync(\"./big-report.json\", \"utf8\"); // ⚠ PERF-002\n  res.send(data);\n});\n",
                    new Expected("PERF-002", Severity.MEDIUM, 2, 2)),
            new Example("P2-3", "PERF-002", Platform.ts_backend, "src/Example.ts",
                    "import bcrypt from \"bcrypt\";\n\nexport async function register(email: string, password: string) {\n  const hash = bcrypt.hashSync(password, 12); // ⚠ PERF-002\n  await users.insert(email, hash);\n}\n",
                    new Expected("PERF-002", Severity.MEDIUM, 4, 4)),
            new Example("P2-4", "PERF-002", Platform.java, "src/Example.java",
                    "return loadOrder(id).thenApply(order -> {\n    Customer c = loadCustomer(order.customerId()).join(); // ⚠ PERF-002\n    return new OrderView(order, c);\n});\n",
                    new Expected("PERF-002", Severity.MEDIUM, 2, 2)),
            new Example("P2-5", "PERF-002", Platform.ts_backend, "src/Example.ts",
                    "app.get(\"/report\", async (req, res) => {\n  const data = await fs.promises.readFile(\"./big-report.json\", \"utf8\");\n  res.send(data);\n});\n",
                    null),
            new Example("P2-6", "PERF-002", Platform.ts_backend, "src/Example.ts",
                    "const config = JSON.parse(fs.readFileSync(\"./config.json\", \"utf8\"));\n\nexport function port() {\n  return config.port;\n}\n",
                    null),
            new Example("P2-7", "PERF-002", Platform.java, "src/Example.java",
                    "public Mono<byte[]> pdf(Long id) {\n    return Mono.fromCallable(() -> legacyPdfService.render(id).get())\n               .subscribeOn(Schedulers.boundedElastic());\n}\n",
                    null),
            new Example("P3-1", "PERF-003", Platform.angular, "src/Example.ts",
                    "ngOnInit(): void {\n  this.route.params.subscribe((params) => {\n    this.userService.getUser(params[\"id\"]).subscribe((user) => { // ⚠ PERF-003\n      this.user = user;\n    });\n  });\n}\n",
                    new Expected("PERF-003", Severity.MEDIUM, 3, 3)),
            new Example("P3-2", "PERF-003", Platform.angular, "src/Example.ts",
                    "this.auth.user$.subscribe(() => {\n  this.settings.load().subscribe((s) => (this.settings = s)); // ⚠ PERF-003\n});\n",
                    new Expected("PERF-003", Severity.LOW, 2, 2)),
            new Example("P3-3", "PERF-003", Platform.angular, "src/Example.ts",
                    "this.orders$.subscribe({\n  next: (orders) => {\n    this.api.stats(orders.map((o) => o.id)).subscribe((s) => (this.stats = s)); // ⚠ PERF-003\n  },\n  error: (e) => this.toast.error(e),\n});\n",
                    new Expected("PERF-003", Severity.MEDIUM, 3, 3)),
            new Example("P3-4", "PERF-003", Platform.angular, "src/Example.ts",
                    "this.route.params\n  .pipe(switchMap((params) => this.userService.getUser(params[\"id\"])))\n  .subscribe((user) => (this.user = user));\n",
                    null),
            new Example("P3-5", "PERF-003", Platform.angular, "src/Example.ts",
                    "this.config$.subscribe((cfg) => {\n  setTimeout(() => this.api.ping(cfg.url).subscribe(), 5000);\n});\n",
                    null),
            new Example("P4-1", "PERF-004", Platform.java, "src/Example.java",
                    "List<Long> blockedIds = blockedUserRepository.findAllIds();\nfor (Order order : orders) {\n    if (blockedIds.contains(order.getUserId())) { // ⚠ PERF-004\n        order.reject();\n    }\n}\n",
                    new Expected("PERF-004", Severity.MEDIUM, 3, 3)),
            new Example("P4-2", "PERF-004", Platform.ts_backend, "src/Example.ts",
                    "const blockedIds: string[] = await loadBlocked();\nconst rejected = orders.filter((o) => blockedIds.includes(o.userId)); // ⚠ PERF-004\n",
                    new Expected("PERF-004", Severity.MEDIUM, 2, 2)),
            new Example("P4-3", "PERF-004", Platform.react, "src/Example.tsx",
                    "export function OrderList({ orders, users }: { orders: Order[]; users: User[] }) {\n  return (\n    <ul>\n      {orders.map((o) => (\n        <li key={o.id}>{users.find((u) => u.id === o.userId)?.name}</li> // ⚠ PERF-004\n      ))}\n    </ul>\n  );\n}\n",
                    new Expected("PERF-004", Severity.MEDIUM, 5, 5)),
            new Example("P4-4", "PERF-004", Platform.java, "src/Example.java",
                    "Set<Long> blockedIds = new HashSet<>(blockedUserRepository.findAllIds());\nfor (Order order : orders) {\n    if (blockedIds.contains(order.getUserId())) order.reject();\n}\n",
                    null),
            new Example("P4-5", "PERF-004", Platform.ts_backend, "src/Example.ts",
                    "for (const doc of docs) {\n  if ([\"draft\", \"review\"].includes(doc.status)) pending.push(doc);\n}\n",
                    null),
            new Example("P4-6", "PERF-004", Platform.ts_backend, "src/Example.ts",
                    "for (const row of rows) {\n  if (this.cache.includes(row.key)) hits++;\n}\n",
                    null),
            new Example("P5-1", "PERF-005", Platform.java, "src/Example.java",
                    "for (String line : lines) {\n    if (line.matches(\"\\\\d{4}-\\\\d{2}-\\\\d{2}\")) { // ⚠ PERF-005\n        dates.add(line);\n    }\n}\n",
                    new Expected("PERF-005", Severity.LOW, 2, 2)),
            new Example("P5-2", "PERF-005", Platform.ts_backend, "src/Example.ts",
                    "for (const row of rows) {\n  const config = JSON.parse(configText); // ⚠ PERF-005\n  row.currency = config.currency;\n}\n",
                    new Expected("PERF-005", Severity.LOW, 2, 2)),
            new Example("P5-3", "PERF-005", Platform.java, "src/Example.java",
                    "List<String> dates = orders.stream()\n        .map(o -> o.createdAt().format(DateTimeFormatter.ofPattern(\"dd.MM.yyyy\"))) // ⚠ PERF-005\n        .toList();\n",
                    new Expected("PERF-005", Severity.LOW, 2, 2)),
            new Example("P5-4", "PERF-005", Platform.java, "src/Example.java",
                    "Pattern datePattern = Pattern.compile(\"\\\\d{4}-\\\\d{2}-\\\\d{2}\");\nfor (String line : lines) {\n    if (datePattern.matcher(line).matches()) dates.add(line);\n}\n",
                    null),
            new Example("P5-5", "PERF-005", Platform.ts_backend, "src/Example.ts",
                    "for (const msg of messages) {\n  handle(JSON.parse(msg.body));\n}\n",
                    null),
            new Example("P5-6", "PERF-005", Platform.ts_backend, "src/Example.ts",
                    "for (const job of incoming) {\n  queue.push(job);\n  queue.sort((a, b) => a.priority - b.priority);\n}\n",
                    null),
            new Example("P6-1", "PERF-006", Platform.java, "src/Example.java",
                    "String csv = \"\";\nfor (User user : users) {\n    csv += user.getName() + \";\"; // ⚠ PERF-006\n}\n",
                    new Expected("PERF-006", Severity.LOW, 3, 3)),
            new Example("P6-2", "PERF-006", Platform.java, "src/Example.java",
                    "String report = header;\nwhile (it.hasNext()) {\n    Row r = it.next();\n    report = report + r.title(); // ⚠ PERF-006\n    report += \"\\n\";\n}\n",
                    new Expected("PERF-006", Severity.LOW, 4, 5)),
            new Example("P6-3", "PERF-006", Platform.java, "src/Example.java",
                    "StringBuilder csv = new StringBuilder();\nfor (User user : users) {\n    csv.append(user.getName()).append(';');\n}\n",
                    null),
            new Example("P6-4", "PERF-006", Platform.java, "src/Example.java",
                    "for (User user : users) {\n    String line = user.getFirstName();\n    line += \" \" + user.getLastName();\n    lines.add(line);\n}\n",
                    null),
            new Example("P6-5", "PERF-006", Platform.java, "src/Example.java",
                    "String stars = \"\";\nfor (int i = 0; i < 5; i++) {\n    stars += \"*\";\n}\n",
                    null)
    );

    static List<SecurityFinding> analyze(String file, String code, Platform platform) {
        return new PerformanceAnalyzer(file, code, platform, PerformanceAnalyzer.SUPPORTED_RULES).analyze();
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
        var finding = analyze("src/Users.java", EXAMPLES.get(0).code(), Platform.java).getFirst();
        assertEquals("Performance", finding.category());
        assertEquals(1.0, finding.confidence());
        assertEquals(null, finding.verified());
        assertEquals(null, finding.suggestedFix());
        assertEquals("    User user = userRepository.findById(userId).orElseThrow(); // ⚠ PERF-001", finding.snippet());
        assertTrue(finding.message().startsWith("Запрос к БД userRepository.findById(...) выполняется на каждой итерации цикла (строка 1)"),
                finding.message());
        assertTrue(finding.message().contains("зависит от userId"));
    }

    @Test void testFilesAndOtherPlatformsAreSkipped() {
        String code = EXAMPLES.get(0).code();
        assertTrue(analyze("src/test/java/UsersTest.java", code, Platform.java).isEmpty());
        assertTrue(analyze("src/UsersTest.java", code, Platform.java).isEmpty());
        assertTrue(analyze("web/users.spec.ts", "for (const id of ids) { await pool.query('x', [id]); }", Platform.ts_backend).isEmpty());
        assertTrue(analyze("src/Users.ts", "for (const id of ids) { await pool.query('x', [id]); }", Platform.react).isEmpty(),
                "PERF-001 только для Java и TS-бэкенда");
        assertTrue(analyze("src/Csv.ts", "let s = '';\nfor (const u of users) {\n  s += u.name;\n}", Platform.ts_backend).isEmpty(),
                "PERF-006 только для Java");
    }

    @Test void suppressionCommentMarksFinding() {
        String code = "for (Long id : ids) {\n    // reviewer-ignore: PERF-001 ids всегда не больше трёх\n"
                + "    users.add(userRepository.findById(id).orElseThrow());\n}";
        var finding = analyze("src/Users.java", code, Platform.java).getFirst();
        assertTrue(finding.suppressed());
        assertFalse(analyze("src/Users.java", code.replace("reviewer-ignore: PERF-001", "note:"), Platform.java).getFirst().suppressed());
    }

    @Test void enabledRulesAndScriptsAreRespected() {
        String code = "app.get(\"/r\", async (req, res) => {\n  res.send(fs.readFileSync(\"a\"));\n});";
        assertEquals(1, analyze("src/routes.ts", code, Platform.ts_backend).size());
        assertTrue(analyze("scripts/build.ts", code, Platform.ts_backend).isEmpty());
        assertTrue(new PerformanceAnalyzer("src/routes.ts", code, Platform.ts_backend, Set.of("PERF-001")).analyze().isEmpty());
        assertThrows(IllegalArgumentException.class,
                () -> new PerformanceAnalyzer("a.ts", code, Platform.ts_backend, Set.of("REL-001")));
    }

    @Test void additionalPatterns() {
        // Express-обработчик в сообщении, именованный импорт, JDBC, Collections.frequency, вложенные циклы
        var sync = analyze("src/r.ts", "import { execSync } from \"node:child_process\";\nrouter.post(\"/build\", (req, res) => {\n"
                + "  execSync(\"make\");\n});", Platform.ts_backend);
        assertEquals(1, sync.size());
        assertTrue(sync.getFirst().message().contains("обработчика router.post(\"/build\")"), sync.getFirst().message());
        var jdbc = analyze("src/A.java", "class A {\n  private final JdbcTemplate template;\n  void a(List<Long> ids) {\n"
                + "    for (Long id : ids) template.queryForObject(\"select 1\", Long.class, id);\n  }\n}", Platform.java);
        assertEquals(List.of("PERF-001:4:MEDIUM"), jdbc.stream().map(f -> f.ruleId() + ":" + f.lineStart() + ":" + f.severity()).toList());
        var frequency = analyze("src/B.java", "List<String> tags = load();\nfor (String t : names) {\n"
                + "    counts.put(t, Collections.frequency(tags, t));\n}", Platform.java);
        assertEquals(List.of("PERF-004:3"), frequency.stream().map(f -> f.ruleId() + ":" + f.lineStart()).toList());
        var big = analyze("src/C.java", "String all = \"\";\nfor (int i = 0; i < 1000; i++) {\n    for (String p : parts) {\n"
                + "        all += p;\n    }\n}", Platform.java);
        assertEquals(List.of("PERF-006:4"), big.stream().map(f -> f.ruleId() + ":" + f.lineStart()).toList());
        assertTrue(big.getFirst().message().contains("(строка 2)"), "внешний цикл, вне которого объявлена строка");
        // Три уровня: два замечания. Второй уровень MEDIUM: x из внешнего колбэка есть в его аргументах.
        var independent = analyze("src/i.service.ts", "a$.subscribe((x) => {\n  b$.subscribe((y) => use(y));\n});", Platform.angular);
        assertEquals(Severity.LOW, independent.getFirst().severity());
        var nested = analyze("src/n.component.ts", "a$.subscribe((x) => {\n  b$.subscribe((y) => {\n"
                + "    c(x, y).subscribe();\n  });\n});", Platform.angular);
        assertEquals(List.of("PERF-003:2:MEDIUM", "PERF-003:3:MEDIUM"),
                nested.stream().map(f -> f.ruleId() + ":" + f.lineStart() + ":" + f.severity()).toList());
    }
}
