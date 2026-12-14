package ru.ssau.autoreview.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import ru.ssau.autoreview.dto.analysis.SecurityFinding;
import ru.ssau.autoreview.entity.enums.Platform;
import ru.ssau.autoreview.entity.enums.Severity;

import static org.assertj.core.api.Assertions.*;

/**
 * Примеры «плохо» и «хорошо» из спецификации правил REL и случаи «когда не срабатывает».
 * Ожидание: список «правило@строка», с пометкой /LOW для пониженной серьёзности и /S для подавленных.
 */
class ReliabilityAnalysisServiceTests {
    private final ReliabilityAnalysisService service = new ReliabilityAnalysisService();

    static Stream<Arguments> cases() {
        return Stream.of(
                Arguments.of("java empty catch", Platform.java, "A.java",
                        "class A{void f(){\ntry {\norderService.save(order);\n} catch (Exception e) {\n}\n}}",
                        List.of("REL-001@4")),
                Arguments.of("java good catch", Platform.java, "A.java",
                        "class A{void f(){\ntry { s.save(o); } catch (Exception e) {\nlog.error(\"x\", e);\nthrow new IllegalStateException(\"x\", e);\n}}}",
                        List.of()),
                Arguments.of("java ignore comment", Platform.java, "A.java",
                        "class A{void f(){ try { x(); } catch (Exception e) {\n// ignore: кеш необязателен\n}}}",
                        List.of()),
                Arguments.of("java interrupted", Platform.java, "A.java",
                        "class A{void f(){ try { Thread.sleep(1); } catch (InterruptedException e) {\nThread.currentThread().interrupt();\n}}}",
                        List.of()),
                Arguments.of("java narrow default", Platform.java, "A.java",
                        "class A{int f(String s){ try { return Integer.parseInt(s); } catch (NumberFormatException e) {\nreturn 0;\n}}}",
                        List.of()),
                Arguments.of("java narrow + comment LOW", Platform.java, "A.java",
                        "class A{void f(){ try { r(); } catch (IOException e) {\n// не страшно\n}}}",
                        List.of("REL-001@1/LOW")),
                Arguments.of("java unused var counter", Platform.java, "A.java",
                        "class A{void f(){ try { r(); } catch (Exception e) {\ncount++;\n}}}",
                        List.of("REL-001@1")),
                Arguments.of("ts empty catch", Platform.ts_backend, "a.ts",
                        "async function f(){\ntry {\nawait api.save(order);\n} catch (e) {\n}\n}",
                        List.of("REL-001@4")),
                Arguments.of("ts catch logs", Platform.ts_backend, "a.ts",
                        "async function f(){ try { await api.save(o); } catch (e) { logger.error('Save failed', e); throw e; } }",
                        List.of()),
                Arguments.of("ts promise catch empty", Platform.ts_backend, "a.ts",
                        "api.save(order).catch(() => {});",
                        List.of("REL-001@1")),
                Arguments.of("ts promise catch noop", Platform.ts_backend, "a.ts",
                        "api.save(order).catch(noop);",
                        List.of("REL-001@1")),
                Arguments.of("ts promise catch handled", Platform.ts_backend, "a.ts",
                        "api.save(order).catch((e) => {\nlogger.error('Save failed', e);\n});",
                        List.of()),
                Arguments.of("ts catch res 500", Platform.ts_backend, "a.ts",
                        "app.get('/', async (req,res) => { try { await x(); } catch { res.status(500).send('fail'); } });",
                        List.of()),
                Arguments.of("java leak", Platform.java, "A.java",
                        "class A{void f() throws Exception{\nConnection conn = dataSource.getConnection();\nPreparedStatement ps = conn.prepareStatement(\"SELECT id FROM users\");\nResultSet rs = ps.executeQuery();\n}}",
                        List.of("REL-003@2","REL-003@3","REL-003@4")),
                Arguments.of("java try-with-resources", Platform.java, "A.java",
                        "class A{void f() throws Exception{\ntry (Connection conn = dataSource.getConnection();\nPreparedStatement ps = conn.prepareStatement(\"SELECT 1\");\nResultSet rs = ps.executeQuery()) {\n}\n}}",
                        List.of()),
                Arguments.of("java close in finally", Platform.java, "A.java",
                        "class A{void f() throws Exception{\nInputStream in = new FileInputStream(f);\ntry { in.read(); } finally { in.close(); }\n}}",
                        List.of()),
                Arguments.of("java direct read", Platform.java, "A.java",
                        "class A{int f(String path) throws IOException{\nInputStream input = new FileInputStream(path);\nreturn input.read();\n}}",
                        List.of("REL-003@2")),
                Arguments.of("java stored read", Platform.java, "A.java",
                        "class A{int f(String path) throws IOException{\nInputStream input = new FileInputStream(path);\nint value = input.read();\nreturn value;\n}}",
                        List.of("REL-003@2")),
                Arguments.of("java returned stream", Platform.java, "A.java",
                        "class A{InputStream f(String path) throws IOException{\nInputStream input = new FileInputStream(path);\nreturn input;\n}}",
                        List.of()),
                Arguments.of("java closed read", Platform.java, "A.java",
                        "class A{int f(String path) throws IOException{\nInputStream input = new FileInputStream(path);\ntry { return input.read(); } finally { input.close(); }\n}}",
                        List.of()),
                Arguments.of("java returned", Platform.java, "A.java",
                        "class A{Connection f() throws Exception{\nConnection c = ds.getConnection();\nreturn c;\n}}",
                        List.of()),
                Arguments.of("java field type not created", Platform.java, "A.java",
                        "class A{void f(){\nConnection c = this.connection;\nc.commit();\n}}",
                        List.of()),
                Arguments.of("ts pool leak", Platform.ts_backend, "a.ts",
                        "async function f(){\nconst client = await pool.connect();\nconst res = await client.query('SELECT id FROM users');\nreturn res.rows;\n}",
                        List.of("REL-003@2")),
                Arguments.of("ts pool released", Platform.ts_backend, "a.ts",
                        "async function f(){\nconst client = await pool.connect();\ntry {\nconst res = await client.query('SELECT 1');\nreturn res.rows;\n} finally {\nclient.release();\n}\n}",
                        List.of()),
                Arguments.of("java wrapped into reader (transfer)", Platform.java, "A.java",
                        "class A{void f() throws Exception{\nInputStream in = new FileInputStream(f);\ntry (BufferedReader r = new BufferedReader(new InputStreamReader(in))) { r.readLine(); }\n}}",
                        List.of()),
                Arguments.of("java stored in field", Platform.java, "A.java",
                        "class A{Socket s; void f() throws Exception{\nSocket local = new Socket(h, 80);\nthis.s = local;\n}}",
                        List.of()),
                Arguments.of("ts returned file without semicolon", Platform.ts_backend, "a.ts",
                        "async function f(){\nconst fh = await fs.promises.open(path, 'r');\nreturn fh\n}",
                        List.of()),
                Arguments.of("ts returned read promise", Platform.ts_backend, "a.ts",
                        "async function f(){\nconst fh = await fs.promises.open(path, 'r');\nreturn fh.read();\n}",
                        List.of("REL-003@2")),
                Arguments.of("ts fs open leak", Platform.ts_backend, "a.ts",
                        "async function f(){\nconst fh = await fs.promises.open(path, 'r');\nreturn await fh.read();\n}",
                        List.of("REL-003@2")),
                Arguments.of("ts fs open closed", Platform.ts_backend, "a.ts",
                        "async function f(){\nconst fh = await fs.promises.open(path, 'r');\ntry { return await fh.read(); } finally { await fh.close(); }\n}",
                        List.of()),
                Arguments.of("ts this.pool leak", Platform.ts_backend, "a.ts",
                        "class R {\nasync all() {\nconst client = await this.pool.connect();\nreturn (await client.query('SELECT 1')).rows;\n}\n}",
                        List.of("REL-003@3")),
                Arguments.of("ts promise catch function", Platform.ts_backend, "a.ts",
                        "p.catch(function () {});",
                        List.of("REL-001@1")),
                Arguments.of("react interval no cleanup", Platform.react, "A.tsx",
                        "useEffect(() => {\nconst id = setInterval(() => setTick(t => t + 1), 1000);\n}, []);",
                        List.of("REL-004@2")),
                Arguments.of("react interval cleanup", Platform.react, "A.tsx",
                        "useEffect(() => {\nconst id = setInterval(() => setTick(t => t + 1), 1000);\nreturn () => clearInterval(id);\n}, []);",
                        List.of()),
                Arguments.of("react listener wrong cleanup", Platform.react, "A.tsx",
                        "useEffect(() => {\nwindow.addEventListener('resize', onResize);\nconst id = setInterval(tick, 1000);\nreturn () => clearInterval(id);\n}, []);",
                        List.of("REL-004@2")),
                Arguments.of("react returns variable", Platform.react, "A.tsx",
                        "useEffect(() => {\nconst unsubscribe = store.subscribe(render);\nreturn unsubscribe;\n}, []);",
                        List.of()),
                Arguments.of("react observer disconnect", Platform.react, "A.tsx",
                        "useEffect(() => {\nconst o = new ResizeObserver(cb);\no.observe(el);\nreturn () => o.disconnect();\n}, []);",
                        List.of()),
                Arguments.of("angular interval", Platform.angular, "a.component.ts",
                        "@Component({selector:'x'})\nexport class X {\nngOnInit() {\ninterval(1000).subscribe(n => this.counter = n);\n}\n}",
                        List.of("REL-004@4")),
                Arguments.of("angular takeUntilDestroyed", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\nngOnInit() {\ninterval(1000)\n.pipe(takeUntilDestroyed(this.destroyRef))\n.subscribe(n => this.counter = n);\n}\n}",
                        List.of()),
                Arguments.of("angular http", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\nngOnInit() {\nthis.http.get('/api').subscribe(r => this.data = r);\n}\n}",
                        List.of()),
                Arguments.of("angular saved + unsubscribe", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\nsub;\nngOnInit() {\nthis.sub = this.form.valueChanges.subscribe(v => this.v = v);\n}\nngOnDestroy() { this.sub.unsubscribe(); }\n}",
                        List.of()),
                Arguments.of("angular service not component", Platform.angular, "a.service.ts",
                        "export class S {\ninit() {\ninterval(1000).subscribe(n => this.c = n);\n}\n}",
                        List.of()),
                Arguments.of("ts floating own async", Platform.ts_backend, "a.ts",
                        "async function save(o) { await db.insert(o); }\nasync function handler(o) {\nsave(o);\nreturn { status: 'saved' };\n}",
                        List.of("REL-005@3")),
                Arguments.of("ts awaited", Platform.ts_backend, "a.ts",
                        "async function save(o) { await db.insert(o); }\nasync function handler(o) {\nawait save(o);\nvoid save(o);\nreturn save(o);\n}",
                        List.of()),
                Arguments.of("ts forEach async", Platform.ts_backend, "a.ts",
                        "items.forEach(async (item) => {\nawait repository.save(item);\n});",
                        List.of("REL-005@1")),
                Arguments.of("ts method floating", Platform.ts_backend, "a.ts",
                        "class S {\nasync load() { await x(); }\ninit() {\nthis.load()\n}\n}",
                        List.of("REL-005@4")),
                Arguments.of("ts fetch then", Platform.react, "a.tsx",
                        "fetch('/api').then(r => r.json()).catch(e => logger.error(e));",
                        List.of()),
                Arguments.of("ts fetch floating", Platform.react, "a.tsx",
                        "function f(){\nfetch('/api/log');\n}",
                        List.of("REL-005@2")),
                Arguments.of("java optional get chain", Platform.java, "A.java",
                        "class A{void f(){\nUser user = userRepository.findById(id).get();\n}}",
                        List.of("REL-006@2")),
                Arguments.of("java optional var unchecked", Platform.java, "A.java",
                        "class A{void f(){\nOptional<User> u = repo.findById(id);\nUser x = u.get();\n}}",
                        List.of("REL-006@3")),
                Arguments.of("java optional var checked", Platform.java, "A.java",
                        "class A{void f(){\nOptional<User> u = repo.findById(id);\nif (u.isPresent()) { use(u.get()); }\n}}",
                        List.of()),
                Arguments.of("java atomic get not optional", Platform.java, "A.java",
                        "class A{void f(){\nint v = counter.get();\nT t = threadLocal.get();\n}}",
                        List.of()),
                Arguments.of("ts map get bang", Platform.ts_backend, "a.ts",
                        "const session = sessions.get(req.cookies.sid)!;\nconst userId = session.userId;",
                        List.of("REL-006@1")),
                Arguments.of("ts createRoot bang", Platform.react, "main.tsx",
                        "createRoot(document.getElementById('root')!).render(<App />);",
                        List.of()),
                Arguments.of("ts not-equals not bang", Platform.ts_backend, "a.ts",
                        "if (map.get(k) !== undefined) { x(); }\nif (a != b) {}",
                        List.of()),
                Arguments.of("ts viewchild decl", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\n@ViewChild('el') el!: ElementRef;\n}",
                        List.of()),
                Arguments.of("java string ==", Platform.java, "A.java",
                        "class A{void f(String role){\nif (role == \"ADMIN\") {\ngrantAccess();\n}\n}}",
                        List.of("REL-007@2")),
                Arguments.of("java string var !=", Platform.java, "A.java",
                        "class A{void f(String a, String b){\nif (a != b) { x(); }\n}}",
                        List.of("REL-007@2")),
                Arguments.of("java null and char and int", Platform.java, "A.java",
                        "class A{void f(String s, char c, int n){\nif (s == null || c == 'a' || n == 3 || s != null) {}\nboolean ok = \"A\".equals(s);\n}}",
                        List.of()),
                Arguments.of("java enum compare", Platform.java, "A.java",
                        "class A{void f(Role r){\nif (r == Role.ADMIN) {}\n}}",
                        List.of()),
                Arguments.of("suppressed", Platform.java, "A.java",
                        "class A{void f(){ try { r(); }\n// reviewer-ignore: REL-001 тестовая заглушка\ncatch (Exception e) {}\n}}",
                        List.of("REL-001@3/S")),
                Arguments.of("REL-007 only java", Platform.ts_backend, "a.ts",
                        "if (role == 'ADMIN') {}",
                        List.of()),
                Arguments.of("node_modules skipped", Platform.ts_backend, "node_modules/x/a.ts",
                        "p.catch(() => {});",
                        List.of()),
                // Доработки tpivt7_26-133 (#53)
                Arguments.of("java var resource", Platform.java, "A.java",
                        "class A{void f() throws Exception {\nvar conn = dataSource.getConnection();\nconn.prepareStatement(\"select 1\").execute();\n}}",
                        List.of("REL-003@2")),
                Arguments.of("java var not resource", Platform.java, "A.java",
                        "class A{void f(){\nvar list = new ArrayList<String>();\nvar n = list.size();\n}}",
                        List.of()),
                Arguments.of("java var try-with-resources", Platform.java, "A.java",
                        "class A{void f(File f) throws IOException {\ntry (var in = new FileInputStream(f)) { in.read(); }\n}}",
                        List.of()),
                Arguments.of("angular field source", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\nprivate tick$ = interval(1000);\nngOnInit() {\nthis.tick$.subscribe(n => this.n = n);\n}\n}",
                        List.of("REL-004@5")),
                Arguments.of("angular unsubscribe outside ngOnDestroy", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\nngOnInit() {\nthis.sub = interval(1000).subscribe(n => this.n = n);\n}\nstop() { this.sub.unsubscribe(); }\n}",
                        List.of("REL-004@4")),
                Arguments.of("angular subscription add", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\nprivate subs = new Subscription();\nngOnInit() {\nthis.subs.add(interval(1000).subscribe(n => this.n = n));\n}\nngOnDestroy(): void {\nthis.subs.unsubscribe();\n}\n}",
                        List.of()),
                Arguments.of("ts then without catch", Platform.react, "a.tsx",
                        "function f(){\nfetch('/api').then(r => r.json()).then(setData);\n}",
                        List.of("REL-005@2")),
                Arguments.of("ts then with rejection handler", Platform.react, "a.tsx",
                        "function f(){\nfetch('/api').then(onData, onError);\nload().then(x => x).finally(done);\n}\nasync function load() { return 1; }",
                        List.of("REL-005@3")),
                Arguments.of("ts Promise.all floating", Platform.ts_backend, "a.ts",
                        "async function f(items) {\nPromise.all(items.map(save));\nawait Promise.allSettled(items.map(save));\nreturn Promise.race([a(), b()]);\n}",
                        List.of("REL-005@2")),
                Arguments.of("angular router navigate", Platform.angular, "a.component.ts",
                        "@Component({})\nexport class X {\ngo() {\nthis.router.navigate(['/orders']);\n}\n}",
                        List.of()),
                Arguments.of("java string method ==", Platform.java, "A.java",
                        "class A{\nString role() { return r; }\nvoid f(){\nif (role() == ADMIN_ROLE) {}\nif (role().length() == 5) {}\nif (other == this.role()) {}\n}}",
                        List.of("REL-007@4", "REL-007@6")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void detectsProblemsAndRespectsExceptions(String name, Platform platform, String file, String source, List<String> expected) {
        var found = service.analyze(file, source, platform).stream()
                .map(f -> f.ruleId() + "@" + f.lineStart()
                        + (f.severity() == Severity.MEDIUM ? "" : "/" + f.severity()) + (f.suppressed() ? "/S" : ""))
                .toList();
        assertThat(found).as(name).containsExactlyElementsOf(expected);
    }

    @Test
    void findingUsesAgreedFormatWithLocation() throws Exception {
        var findings = service.analyze("src/Access.java",
                "class Access {\n  void check(String role) {\n    if (role == \"ADMIN\") { grant(); }\n  }\n}", Platform.java);

        assertThat(findings).singleElement().satisfies(finding -> {
            assertThat(finding.ruleId()).isEqualTo("REL-007");
            assertThat(finding.category()).isEqualTo("Reliability");
            assertThat(finding.severity()).isEqualTo(Severity.MEDIUM);
            assertThat(finding.file()).isEqualTo("src/Access.java");
            assertThat(finding.lineStart()).isEqualTo(3);
            assertThat(finding.lineEnd()).isEqualTo(3);
            assertThat(finding.snippet()).isEqualTo("    if (role == \"ADMIN\") { grant(); }");
            assertThat(finding.message()).isNotBlank();
            assertThat(finding.recommendation()).contains(".equals()");
        });
        var json = new ObjectMapper().valueToTree(findings.getFirst());
        assertThat(json.path("rule_id").asText()).isEqualTo("REL-007");
        assertThat(json.path("line_start").asInt()).isEqualTo(3);
        assertThat(json.has("suggested_fix")).isTrue();
    }

    @Test
    void multiLineFindingKeepsRange() {
        var finding = service.analyze("A.java", "class A {\n void f() {\n  try { r(); } catch (Exception e) {\n  }\n }\n}",
                Platform.java).getFirst();
        assertThat(finding.lineStart()).isEqualTo(3);
        assertThat(finding.lineEnd()).isEqualTo(4);
    }

    @Test
    void cleanCodeHasNoFindings() {
        assertThat(service.analyze("src/Clean.java", "class Clean { int sum(int a, int b) { return a + b; } }", Platform.java)).isEmpty();
        assertThat(service.analyze("src/empty.ts", "", Platform.ts_backend)).isEmpty();
    }

    @Test
    void runsOnlySelectedRulesForSupportedPlatforms() {
        String source = "class A { void f(String s) { try { x(); } catch (Exception e) {} if (s == \"a\") {} } }";
        assertThat(service.analyze("A.java", source, Platform.java, Set.of("REL-007")))
                .extracting(SecurityFinding::ruleId).containsExactly("REL-007");
        assertThat(service.analyze("A.java", source, Platform.java, Set.of())).isEmpty();
        assertThat(service.analyze("a.ts", "if (s == 'a') {}", Platform.ts_backend, Set.of("REL-007"))).isEmpty();
    }

    @Test
    void rejectsUnknownRulesAndMissingInput() {
        assertThatThrownBy(() -> service.analyze("A.java", "", Platform.java, Set.of("REL-002")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.analyze(" ", "", Platform.java)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.analyze("A.java", null, Platform.java)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> service.analyze("A.java", "", null)).isInstanceOf(NullPointerException.class);
    }
}
