# Методы анализа безопасности

`SecurityAnalysisService` — самостоятельный Spring-сервис для анализа уже полученного исходного текста. Ему не нужны БД, GitHub или LLM. Код не исполняется. Состояние анализа создаётся отдельно для каждого вызова, поэтому сервис можно использовать параллельно.

```java
List<SecurityFinding> findings = securityAnalysisService.analyze(
    "src/auth.ts", source, Platform.ts_backend);

// При необходимости выполнить только выбранные из поддерживаемых правил:
List<SecurityFinding> selected = securityAnalysisService.analyze(
    "src/auth.ts", source, Platform.ts_backend, Set.of("SEC-001", "SEC-009"));
```

Пустой набор правил отключает все проверки. Неизвестный или ещё не реализованный ID вызывает `IllegalArgumentException`, а не молча пропускается. Путь обязателен, исходный текст и платформа не могут быть `null`. Пустой файл возвращает пустой список. Результат неизменяемый.

## Реализованные проверки

| Правило | Поддерживаемые случаи |
|---|---|
| SEC-001 | Строковые секреты в присваиваниях и полях объектов; форматы Stripe/AWS/GitHub/закрытого ключа/JWT независимо от имени; клиентские `VITE_*` и `REACT_APP_*` с SECRET/PRIVATE/PASSWORD; токены в localStorage/sessionStorage. Не секреты: имена, оканчивающиеся на `param`, `property`, `attribute`, `claim`, `column`, `storage_key` и подобные, ключи настроек `a.b.c`, плейсхолдеры `${...}` и `{{...}}` (цикл обратной связи #123, [результат](../../dataset/results/feedback-cycle-SEC-001.md)) |
| SEC-004 | React `dangerouslySetInnerHTML` с непосредственно заданным `__html`, присваивания innerHTML/outerHTML, document.write и insertAdjacentHTML; Angular bypassSecurityTrust* и присваивания innerHTML/outerHTML |
| SEC-005 | Java MessageDigest/Cipher.getInstance и Node.js crypto.createHash/createHmac/createCipheriv с литеральным именем слабого алгоритма; быстрые хеши для паролей в том же выражении/операторе |
| SEC-009 | eval, new Function, строковые выражения в setTimeout/setInterval; литеральный код получает INFO, динамический — HIGH |
| SEC-002 | Java: Statement/Connection/EntityManager/Session/JdbcTemplate с SQL, собранным через `+`, `+=`, StringBuilder.append, String.format, formatted, concat. TS-бэкенд: `pool/client/db.query` (node-postgres) с шаблонной строкой или конкатенацией. CRITICAL, если подставлено значение из HTTP-запроса, иначе HIGH; числовые параметры и константы не считаются |
| SEC-006 | `sh -c`, `bash -c`, `cmd /c`, `powershell -command` в ProcessBuilder (в том числе через List.of и массив); Runtime.exec одной строкой с подстановкой (MEDIUM); exec/execSync и spawn/execFile с `shell: true` из `child_process`, включая алиасы импорта и promisify |
| SEC-007 | Paths.get, Path.of, Files.*, new File/FileInputStream/…, resolve в Java; fs.readFile*/writeFile*/createReadStream/createWriteStream, fs.promises, res.sendFile/download в TS. Срабатывает только на значение из HTTP-запроса; basename, getName, getFileName, нормализация с проверкой startsWith и `sendFile` с `root` замечание снимают |
| SEC-008 | Только Java: readObject/readUnshared у ObjectInputStream без setObjectInputFilter (HIGH для потока из запроса, сокета, загрузки, иначе MEDIUM); Jackson enableDefaultTyping и activateDefaultTyping с LaissezFaire или неизвестным валидатором; XMLDecoder; XStream.fromXML без allowTypes |
| SEC-010 | Spring: allowedOrigins/allowedOriginPatterns/addAllowedOrigin*/setAllowedOrigins с `*`, `@CrossOrigin`, ручные заголовки. Express: `cors()`, `origin: true`, отражающая функция origin, setHeader/header. HIGH — отражение origin вместе с credentials, LOW — `*` с credentials (ошибка конфигурации) или `*` без credentials |

Проверки учитывают платформу. Файлы в node_modules, dist, build, target, .git, а также *.min.js и *.d.ts пропускаются. Тестовые секреты сохраняются с INFO. Для секретов учитываются стоп-слова из спецификации, пути, URL, публикуемые ключи и строки с пробелами. Непосредственный результат DOMPurify.sanitize/sanitizeHtml и литеральный HTML не считаются XSS.

## Формат замечания

`SecurityFinding` сериализуется в согласованный формат раздела 4 спецификации: `rule_id`, `category`, `severity`, `confidence`, `verified`, `file`, `line_start`, `line_end`, `snippet`, `message`, `recommendation`, `suggested_fix`, `suppressed`.

Строки нумеруются с 1 по исходному тексту, включая CRLF. Цитата содержит первую строку места обнаружения, максимум 200 символов с многоточием при усечении. Для статических проверок `confidence=1.0`, `verified=null`, `suggested_fix=null`. Описание и рекомендация на русском языке.

Комментарий `reviewer-ignore: SEC-009 причина` на строке замечания или непосредственно перед ней выставляет `suppressed=true`. Причина обязательна. Подавленные замечания остаются в результате для JSON; интерфейс при подключении должен скрывать их. Текст внутри строкового литерала не считается комментарием подавления.

Серверные правила SEC-002, SEC-006, SEC-007, SEC-008 и SEC-010 реализованы в `ServerSecurityAnalyzer` по странице требований «Требования к правилам безопасности SEC-002-006-007-008-010» (#36). Они проверяют только Java и TS-бэкенд, тестовые файлы (`src/test`, `*Test.java`, `*.spec.ts`, `*.test.ts`, `__tests__`, `fixtures`) пропускаются. Источник «данные HTTP-запроса» отслеживается внутри метода: параметры с @RequestParam, @PathVariable, @RequestBody, @RequestHeader, @CookieValue, @ModelAttribute, вызовы getParameter, getHeader, getQueryString, getOriginalFilename, в TS `req.query`, `req.body`, `req.params`, `req.headers`, `req.cookies`, `req.file`, и переменные, присвоенные из них. Тексты сообщений и рекомендаций взяты со страницы требований; если SQL собран выше вызова, сообщение называет строку сборки. При включённой LLM замечания SEC-002 дополнительно проверяет промпт `SEC-002/verify`.

## Границы реализации

Это лексический анализатор, а не полный движок из спецификации. Сканер различает комментарии, идентификаторы, строковые литералы, шаблонные строки и вложенные скобки; сохраняет исходные позиции. Он не строит AST через tree-sitter и не разрешает типы, импорты, алиасы, константы и потоки данных. Например, алиасы `crypto`, литеральные константы в отдельных переменных, HTML через вынесенный объект `dangerouslySetInnerHTML`, строка в переменной таймера и вызовы внутри интерполяции шаблонов требуют будущего AST-анализа. Регулярные выражения TypeScript и экранирование Unicode не разбираются как отдельные языковые конструкции. Возможны пропуски и ложные срабатывания; анализ не является доказательством безопасности.

Для серверных правил поток данных виден только внутри одного метода (Java) или внешней функции с колбэками (TS): значение из поля класса, конфигурации или другого метода считается значением неизвестного происхождения. SEC-007 в этом случае не срабатывает, SEC-002 и SEC-006 дают HIGH. Валидатор Jackson, построенный в другом файле, даёт MEDIUM. SEC-003 выполняется только с LLM ([LLM-правила](llm.md#llm-правила-rel-002-и-sec-003)). Сервис вызывается воркером анализа PR ([анализ](analyses.md)); каталог `/api/v1/rules` возвращает `available=true` для девяти реализованных правил безопасности.

## Проверка

`SecurityAnalysisServiceTests` проверяет положительные и отрицательные примеры, платформы, формат JSON, координаты и CRLF, санитайзеры, комментарии, подавления, выбор правил, исключённые пути, пустой ввод, независимые замечания на одной строке и отсутствие состояния между вызовами. `ServerSecurityAnalyzerTests` прогоняет все примеры S2-1…S10-8 со страницы требований (правило, серьёзность, строки или «замечаний нет»), тексты сообщений, отключение правил, подавление, пропуск тестовых файлов и фронтенда. Тесты выполняются обычной командой `./mvnw test`, без PostgreSQL.
