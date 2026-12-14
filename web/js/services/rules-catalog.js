// Категории в порядке отображения: ключ RuleCategory на бэкенде → русское название
const CHECK_CATEGORIES = new Map([
  ['Security', 'Безопасность'],
  ['Reliability', 'Надёжность'],
  ['Performance', 'Производительность'],
  ['Maintainability', 'Сопровождаемость'],
  ['Accessibility', 'Доступность']
]);

const ACCESSIBILITY_LIMITATIONS = 'Проверяются HTML-теги в файлах `.tsx`. Анализатор пропускает компоненты с заглавной буквы, файлы `*.test.tsx`, `*.spec.tsx`, `*.stories.tsx` и каталоги `__tests__`, `test`, `tests`, `fixtures`.';

// Каталог правил SEC-001–SEC-010, REL-001–REL-007, PERF-001–PERF-006, MNT-001 и A11Y-001–A11Y-006.
// Тексты основаны на спецификации проверок 1.4 и требованиях на вики (SEC #36, REL #50, MNT #43, PERF #46, A11Y #107).
// Правила загружаются в БД миграциями V3__seed_rule_catalogue.sql и V10__seed_accessibility_rules.sql.
// Метаданные и доступность правил приходят из GET /api/v1/rules; описания (docs) и CWE — отсюда,
// потому что GET /api/v1/rules/{rule_id} пока не реализован. Формат повторяет поля rules.docs.
// В текстах `...` — встроенный код; в примерах отступы восстановлены по скобкам.
const RulesCatalog = [
  {
    "id": "SEC-001",
    "title": "Секреты в коде и токены в браузерном хранилище",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "HIGH",
    "stage": 1,
    "cwe": [
      "CWE-798",
      "CWE-922"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH; MEDIUM для токенов в браузерном хранилище.",
    "docs": {
      "what": [
        "Пароли, API-ключи, токены, JWT-секреты и другие учётные данные записаны в исходном коде строковым литералом.",
        "В клиентском коде (React, Angular) дополнительно проверяем секреты в переменных окружения, которые попадают в браузерный бандл, объекты конфигурации вроде `environment.ts`, а также сохранение токенов доступа в `localStorage` и `sessionStorage`."
      ],
      "examples": [
        {
          "platform": "Java (Spring Boot)",
          "bad": "private static final String JWT_SECRET = \"super-secret-key-12345\";",
          "good": "@Value(\"${jwt.secret}\")\nprivate String jwtSecret;",
          "note": ""
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "const apiKey = \"sk_live_0123456789abcdefABCDEF\";",
          "good": "const apiKey = process.env.API_KEY;",
          "note": ""
        },
        {
          "platform": "React (Vite)",
          "bad": "const key = import.meta.env.VITE_STRIPE_SECRET_KEY;",
          "good": "const key = import.meta.env.VITE_STRIPE_PUBLISHABLE_KEY;",
          "note": "Всё, что попадает в клиентский бандл, публично. Публикуемый ключ допустим, секретный должен жить только на сервере."
        },
        {
          "platform": "Angular (environment.ts)",
          "bad": "export const environment = {\n  apiUrl: \"https://api.example.com\",\n  stripeSecretKey: \"sk_live_0123456789abcdefABCDEF\",\n};",
          "good": "export const environment = {\n  apiUrl: \"https://api.example.com\",\n  stripePublishableKey: \"pk_live_0123456789abcdefABCDEF\",\n};",
          "note": ""
        },
        {
          "platform": "React / Angular (хранение токена)",
          "bad": "localStorage.setItem(\"accessToken\", token);",
          "good": "// Сервер устанавливает cookie: Set-Cookie: session=...; HttpOnly; Secure; SameSite=Lax\nawait fetch(\"/api/login\", {\n  method: \"POST\",\n  credentials: \"include\",\n  headers: { \"Content-Type\": \"application/json\" },\n  body: JSON.stringify(credentials),\n});",
          "note": ""
        }
      ],
      "why": [
        "Компилятор не считает секрет ошибкой, и приложение работает. Проблема проявляется позже: исходники попадают в Git, к ним получают доступ другие люди, а сам секрет остаётся в истории коммитов, даже если строку потом удалить. В клиентском бандле секрет виден любому посетителю сайта через DevTools.",
        "Токен в `localStorage` доступен любому скрипту на странице: при XSS-уязвимости (в том числе в стороннем скрипте) злоумышленник одной строкой прочитает токен и получит доступ к аккаунту. Cookie с флагом `HttpOnly` из JavaScript недоступна."
      ],
      "conditions": [
        "Имя переменной, поля или ключа объекта совпадает (без учёта регистра) с шаблоном `password|passwd|pwd|secret|api[_-]?key|token|private[_-]?key|credential`.",
        "Присваиваемое значение — непустой строковый литерал длиной от 8 символов.",
        "Независимо от имени срабатывает, если значение соответствует известному формату ключа (таблица ниже).",
        "React: чтение `import.meta.env.VITE_*` и `process.env.REACT_APP_*`, в имени которых есть SECRET, PRIVATE или PASSWORD.",
        "Angular: в файлах `environment*.ts` ключ объекта содержит secret, private или password, либо значение соответствует формату из таблицы ниже. Префикс `pk_` (публикуемый ключ) не является нарушением.",
        "React и Angular: вызов `localStorage.setItem(...)` или `sessionStorage.setItem(...)`, а также присваивание `localStorage[\"...\"] = ...`, если ключ (первый аргумент) содержит token, jwt, access, refresh, auth, session или bearer (без учёта регистра). Серьёзность MEDIUM."
      ],
      "key_formats": [
        {
          "format": "Секретный ключ Stripe",
          "how": "начинается с `sk_live_`",
          "example": "sk_live_51HxTestExampleKey000"
        },
        {
          "format": "Ключ доступа AWS",
          "how": "`AKIA` и ещё 16 заглавных букв или цифр",
          "example": "AKIAIOSFODNN7EXAMPLE"
        },
        {
          "format": "Токен GitHub",
          "how": "начинается с `ghp_`",
          "example": "ghp_ExampleExampleExampleExample0000"
        },
        {
          "format": "Закрытый ключ",
          "how": "строка содержит `-----BEGIN` и `PRIVATE KEY-----`",
          "example": "-----BEGIN RSA PRIVATE KEY-----"
        },
        {
          "format": "JWT",
          "how": "три сегмента base64url через точку, первые два начинаются с `eyJ` (регулярное выражение `eyJ[\\w-]+\\.eyJ[\\w-]+\\.[\\w-]+`)",
          "example": "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxIn0.dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        }
      ],
      "except": [
        "Значение читается из конфигурации или окружения: `process.env.X`, `@Value`, `System.getenv`.",
        "Имя совпадает с шаблоном, но по смыслу не секрет: имя заканчивается на label, type, field, name, hint, placeholder, url, header, length, pattern или начинается с cache, storage, sort (например, `passwordLabel`, `tokenType`, `cacheKey`). Список стоп-слов хранится в настройках правила и проверяется кодом.",
        "Значение содержит пробел (например, \"Введите пароль\"): ключи и пароли в коде пробелов не содержат, а подписи и сообщения — содержат.",
        "Значение — URL или путь без учётных данных (начинается с http, `/` или `./` и не содержит @).",
        "Файлы тестов и фикстур (`*Test.java`, `*.spec.ts`, `__tests__/`): замечание не отбрасывается, а понижается до INFO."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает код: все условия и исключения выше проверяются без обращения к LLM.",
      "overlap": "",
      "recommendation": "Вынести секрет в переменную окружения или менеджер секретов. Если секрет уже попал в репозиторий, считать его скомпрометированным и перевыпустить. Токены доступа хранить в cookie с флагами `HttpOnly`, `Secure`, `SameSite` либо держать access-токен в памяти приложения."
    }
  },
  {
    "id": "SEC-002",
    "title": "Конкатенация данных в SQL-запросе",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "HIGH",
    "stage": 1,
    "cwe": [
      "CWE-89"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH; CRITICAL, если данные приходят из HTTP-запроса.",
    "docs": {
      "what": [
        "SQL-строка собирается через конкатенацию, интерполяцию или форматирование с подстановкой значения переменной и передаётся на выполнение."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "@GetMapping(\"/users\")\npublic User find(@RequestParam String email) throws SQLException {\n    String sql = \"SELECT * FROM users WHERE email = '\" + email + \"'\";\n    ResultSet rs = statement.executeQuery(sql);\n    return map(rs);\n}",
          "good": "PreparedStatement ps = conn.prepareStatement(\"SELECT * FROM users WHERE email = ?\");\nps.setString(1, email);\nResultSet rs = ps.executeQuery();",
          "note": "Плохо: значение из запроса. Хорошо: параметризованный запрос."
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "app.get(\"/users\", async (req, res) => {\n  const email = req.query.email;\n  const { rows } = await pool.query(`SELECT * FROM users WHERE email = '${email}'`);\n  res.json(rows);\n});",
          "good": "const { rows } = await pool.query(\"SELECT * FROM users WHERE email = $1\", [email]);",
          "note": "Плохо: шаблонная строка из req.query. Хорошо: плейсхолдер $1."
        },
        {
          "platform": "Java",
          "bad": "List<Order> byStatus(String status) {\n    return em.createQuery(\"select o from Order o where o.status = '\" + status + \"'\", Order.class)\n             .getResultList();\n}",
          "good": "private static final String TABLE = \"users\";\nList<User> all() {\n    return jdbcTemplate.query(\"SELECT * FROM \" + TABLE, mapper);\n}",
          "note": "Плохо: значение неизвестного происхождения. Хорошо: конкатенация только констант."
        }
      ],
      "why": [
        "Подставленное значение становится частью SQL-команды. Ввод `' OR '1'='1` возвращает всех пользователей, а `'; DROP TABLE users; --` может уничтожить данные. Компилятор видит обычную строку и не знает, что в неё попало значение из запроса пользователя."
      ],
      "conditions": [
        "Найден вызов, выполняющий SQL: Java: `execute`, `executeQuery`, `executeUpdate`, `executeLargeUpdate`, `addBatch` у переменной типа `Statement`; `prepareStatement`, `prepareCall` у `Connection`; `createQuery`, `createNativeQuery` у `EntityManager` или `Session`; `query*`, `update`, `execute`, `batchUpdate` у `JdbcTemplate` и `NamedParameterJdbcTemplate`.; TS-бэкенд: `query` у переменной с именем `pool`, `client`, `db`, `conn`, `connection` или созданной через `new Pool(...)`, `new Client(...)`, `pool.connect()`.",
        "Первый аргумент вызова похож на SQL: содержит литеральную часть, в которой встречается одно из слов `SELECT`, `INSERT`, `UPDATE`, `DELETE`, `MERGE`, `WITH`, `CALL` (без учёта регистра), либо это переменная, которой такая строка присвоена в этом же методе. Это условие отсекает одноимённые методы вроде `ExecutorService.execute(task)`.",
        "Строка собрана одним из способов: `+` или `+=`, `String.format(...)`, `.formatted(...)`, `.concat(...)`, `StringBuilder.append(...)` с последующим `toString()`, шаблонная строка с `${...}`.",
        "В строке есть хотя бы одна нелитеральная часть.",
        "Серьёзность: HIGH. CRITICAL, если хотя бы одна нелитеральная часть прослеживается до данных HTTP-запроса в том же методе."
      ],
      "key_formats": null,
      "except": [
        "Все части строки литеральные или константы.",
        "Нелитеральная часть объявлена в этом же методе с типом `int`, `long`, `short`, `byte`, `double`, `float`, `boolean`, их обёртками или `UUID`. SQL-код через такое значение не подставить.",
        "Значения передаются плейсхолдерами: `?` в JDBC, `:name` в JPA и JdbcTemplate, `$1` в node-postgres.",
        "Динамическое имя таблицы или столбца из белого списка. Это решает LLM после MVP, сейчас такое место подавляется комментарием `reviewer-ignore`."
      ],
      "llm_role": "Получает метод целиком. Определяет, откуда берётся подставляемое значение (ввод пользователя, константа, белый список) и действительно ли оно попадает в SQL. Возвращает вердикт и уверенность.",
      "overlap": "",
      "recommendation": "Используйте параметризованный запрос: PreparedStatement с плейсхолдером ? в Java, плейсхолдеры $1, $2 с массивом значений в node-postgres. Значения не должны попадать в текст SQL.",
      "limitations": "Источник значения отслеживается только внутри метода. Имена таблиц из белого списка не распознаются, подавляйте их комментарием"
    }
  },
  {
    "id": "SEC-003",
    "title": "Отсутствие авторизации для изменяющей операции",
    "category": "Security",
    "check_type": "llm",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "HIGH",
    "stage": 2,
    "cwe": [
      "CWE-862",
      "CWE-639"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH; MEDIUM, если нет только проверки владельца.",
    "docs": {
      "what": [
        "Обработчик API изменяет или удаляет данные, но не защищён проверкой доступа. Отдельно проверяем, что при операции над конкретным объектом (по id из запроса) есть проверка, что объект принадлежит пользователю или у него есть нужная роль."
      ],
      "examples": [
        {
          "platform": "Java (Spring Boot)",
          "bad": "@DeleteMapping(\"/posts/{id}\")\npublic void deletePost(@PathVariable Long id) {\n    postRepository.deleteById(id);\n}",
          "good": "@DeleteMapping(\"/posts/{id}\")\npublic void deletePost(@PathVariable Long id, Principal principal) {\n    Post post = postRepository.findById(id).orElseThrow();\n    if (!post.getAuthor().getUsername().equals(principal.getName())) {\n        throw new AccessDeniedException(\"Not the owner\");\n    }\n    postRepository.delete(post);\n}",
          "note": ""
        },
        {
          "platform": "TypeScript (Express)",
          "bad": "app.delete(\"/posts/:id\", async (req, res) => {\n  await pool.query(\"DELETE FROM posts WHERE id = $1\", [req.params.id]);\n  res.sendStatus(204);\n});",
          "good": "app.delete(\"/posts/:id\", requireAuth, async (req, res) => {\n  const { rows } = await pool.query(\n    \"SELECT author_id FROM posts WHERE id = $1\", [req.params.id]);\n  if (rows.length === 0) return res.sendStatus(404);\n  if (rows[0].author_id !== req.user.id) return res.sendStatus(403);\n  await pool.query(\"DELETE FROM posts WHERE id = $1\", [req.params.id]);\n  res.sendStatus(204);\n});",
          "note": "`requireAuth` — middleware проекта, которое проверяет сессию и заполняет `req.user`. Тип `req.user` объявляется через расширение типов Express."
        }
      ],
      "why": [
        "Для компилятора оба варианта корректны. Но в плохом варианте любой анонимный пользователь может удалить любой пост, а даже при наличии авторизации залогиненный пользователь может подставить чужой id (уязвимость IDOR). Это семантическая проблема, которую не найти сопоставлением по шаблону: защита может быть в аннотации, в цепочке middleware или в глобальной конфигурации."
      ],
      "conditions": [
        "Анализатор находит обработчики с методами POST, PUT, PATCH, DELETE. GET-обработчики в первой версии не проверяются.",
        "Для каждого обработчика собирается контекст: аннотации Spring (`@PreAuthorize`, `@Secured`, `@RolesAllowed`), middleware в цепочке маршрута (`requireAuth`, `passport.authenticate`), глобальная конфигурация безопасности (`SecurityFilterChain`, `app.use(auth)` до регистрации маршрута), тело метода.",
        "LLM отвечает на два вопроса: (а) защищён ли обработчик аутентификацией или ролью; (б) если операция идёт над объектом по идентификатору из запроса, проверяется ли принадлежность объекта пользователю.",
        "Нет (а): HIGH. Есть (а), но нет (б): MEDIUM с пометкой «возможен IDOR»."
      ],
      "key_formats": null,
      "except": [
        "Публичные по назначению маршруты: регистрация, вход, health-check, webhook с проверкой подписи.",
        "Маршруты, закрытые глобальным фильтром или middleware.",
        "Операции администратора, защищённые ролью."
      ],
      "llm_role": "Основной исполнитель правила. Анализатор выделяет обработчики и собирает контекст, а вывод делает модель. Ответ в JSON: `protected`, `ownership_checked`, `evidence` (цитата строки из файла), `confidence`. Если цитаты `evidence` нет в файле, ответ отбрасывается.",
      "overlap": "",
      "recommendation": "Требовать аутентификацию на маршруте. В теле обработчика проверять, что объект принадлежит текущему пользователю или у пользователя есть нужная роль."
    }
  },
  {
    "id": "SEC-004",
    "title": "XSS через небезопасный вывод HTML",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "react",
      "angular"
    ],
    "default_severity": "HIGH",
    "stage": 1,
    "cwe": [
      "CWE-79"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH.",
    "docs": {
      "what": [
        "Непроверенные данные вставляются в страницу как HTML в обход автоматического экранирования фреймворка."
      ],
      "examples": [
        {
          "platform": "React",
          "bad": "<div dangerouslySetInnerHTML={{ __html: comment.text }} />",
          "good": "<div>{comment.text}</div>",
          "note": "Если HTML действительно нужен, значение очищается санитайзером: `__html: DOMPurify.sanitize(comment.text)`."
        },
        {
          "platform": "Angular",
          "bad": "this.html = this.sanitizer.bypassSecurityTrustHtml(comment.text);",
          "good": "<p>{{ comment.text }}</p>",
          "note": "Привязка `[innerHTML]=\"comment.text\"` без `bypassSecurityTrust*` безопасна: Angular сам очищает такой HTML. Нарушением считается только отключение очистки."
        }
      ],
      "why": [
        "Злоумышленник сохраняет в комментарии `<img src=x onerror=\"...\">`, и код выполняется в браузере каждого, кто откроет страницу: кража токенов, действия от имени пользователя. Компилятор не отличает безопасную строку от опасной."
      ],
      "conditions": [
        "React: атрибут `dangerouslySetInnerHTML`; присваивание `.innerHTML` или `.outerHTML`; вызовы `insertAdjacentHTML`, `document.write`.",
        "Angular: вызовы `bypassSecurityTrustHtml`, `bypassSecurityTrustScript`, `bypassSecurityTrustStyle`, `bypassSecurityTrustUrl`, `bypassSecurityTrustResourceUrl`; присваивание `nativeElement.innerHTML`.",
        "Значение — не строковый литерал и не результат вызова санитайзера (`DOMPurify.sanitize`, `sanitizeHtml`)."
      ],
      "key_formats": null,
      "except": [
        "Значение — литерал или константа.",
        "Значение обёрнуто в `DOMPurify.sanitize(...)`.",
        "Angular `[innerHTML]` без `bypassSecurityTrust*`."
      ],
      "llm_role": "Определяет по контексту происхождение значения: ввод пользователя или ответ API (риск) либо доверенный статический контент, например разметка, собранная при сборке из Markdown (не риск). Возвращает вердикт и уверенность.",
      "overlap": "Частично дублирует `react/no-danger` (ESLint). Наша добавочная ценность: распознавание санитайзера и оценка происхождения данных.",
      "recommendation": "Выводить значение как текст (`{value}`, `{{ value }}`). Если HTML необходим, очищать его через `DOMPurify.sanitize()` (React) или не использовать `bypassSecurityTrust*` (Angular)."
    }
  },
  {
    "id": "SEC-005",
    "title": "Слабый алгоритм хеширования или шифрования",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "HIGH",
    "stage": 1,
    "cwe": [
      "CWE-327",
      "CWE-916"
    ],
    "severity_note": "Серьёзность HIGH для паролей, иначе MEDIUM.",
    "docs": {
      "what": [
        "Используются устаревшие или небезопасные алгоритмы: MD5, SHA-1, DES, 3DES, RC4, режим ECB. Отдельно проверяется хеширование паролей быстрыми хеш-функциями (SHA-256, SHA-512 без специального алгоритма): сами по себе они надёжны, но для паролей не подходят."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "MessageDigest md = MessageDigest.getInstance(\"MD5\");\nbyte[] hash = md.digest(password.getBytes());",
          "good": "PasswordEncoder encoder = new BCryptPasswordEncoder();\nString hash = encoder.encode(password);",
          "note": ""
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "const hash = crypto.createHash(\"md5\").update(password).digest(\"hex\");",
          "good": "const hash = await bcrypt.hash(password, 12);",
          "note": ""
        }
      ],
      "why": [
        "MD5 и SHA-1 устарели: для них известны коллизии и есть готовые таблицы для подбора. Но для паролей плоха любая быстрая хеш-функция, включая SHA-256: видеокарта перебирает миллиарды вариантов в секунду, поэтому слабые пароли подбираются очень быстро. Для паролей нужны намеренно медленные алгоритмы с солью (bcrypt, scrypt, Argon2). Режим ECB шифрует одинаковые блоки одинаково и выдаёт структуру данных. Код при этом работает, и компилятор молчит."
      ],
      "conditions": [
        "Java: `MessageDigest.getInstance` с `\"MD5\"`, `\"SHA-1\"` или `\"SHA1\"`; `Cipher.getInstance` с `\"DES\"`, `\"DESede\"`, `\"RC4\"`, `\"AES\"` без указания режима (по умолчанию это ECB) или с `/ECB/` в строке.",
        "TypeScript: `crypto.createHash(\"md5\" | \"sha1\")`, `crypto.createHmac(\"md5\" | \"sha1\", ...)`, `crypto.createCipheriv` с des, rc4 или ecb в названии алгоритма.",
        "Серьёзность HIGH, если в том же методе встречается идентификатор password, passwd или pwd. Иначе MEDIUM.",
        "Хеширование пароля быстрым алгоритмом: `MessageDigest.getInstance(\"SHA-256\" | \"SHA-512\")` или `crypto.createHash(\"sha256\" | \"sha512\")`, если хешируемое значение — переменная с именем password, passwd или pwd. Серьёзность HIGH, CWE-916."
      ],
      "key_formats": null,
      "except": [
        "Рядом с вызовом есть слова etag, checksum, cache, fingerprint: серьёзность понижается до LOW (это не защитный хеш).",
        "SHA-256 и SHA-512 для чего угодно, кроме паролей (целостность файлов, подписи, идентификаторы): не нарушение."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "",
      "recommendation": "Для паролей использовать bcrypt, scrypt или Argon2. Для целостности данных SHA-256 и выше. Для шифрования AES-GCM."
    }
  },
  {
    "id": "SEC-006",
    "title": "Командная инъекция",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "HIGH",
    "stage": 2,
    "cwe": [
      "CWE-78"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH; CRITICAL, если данные приходят из HTTP-запроса; MEDIUM без shell.",
    "docs": {
      "what": [
        "Команда операционной системы формируется из строки с подстановкой внешних данных и выполняется через оболочку (shell)."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "@PostMapping(\"/ping\")\npublic String ping(@RequestParam String host) throws IOException {\n    Process p = new ProcessBuilder(\"sh\", \"-c\", \"ping -c 1 \" + host).start();\n    return read(p);\n}",
          "good": "new ProcessBuilder(\"ping\", \"-c\", \"1\", host).start();",
          "note": "Плохо: sh -c со значением из запроса. Хорошо: раздельные аргументы без оболочки."
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "import { exec } from \"node:child_process\";\n\nexport function convert(file: string) {\n  exec(`convert ${file} out.png`, (err) => log(err));\n}",
          "good": "import { execFile } from \"child_process\";\nexecFile(\"git\", [\"log\", \"--oneline\", branch], onDone);",
          "note": "Плохо: exec с шаблонной строкой. Хорошо: execFile с массивом."
        },
        {
          "platform": "Java",
          "bad": "void archive(String name) throws IOException {\n    Runtime.getRuntime().exec(\"tar -czf backup.tgz \" + name);\n}",
          "good": "new ProcessBuilder(\"sh\", \"-c\", \"ls -la /var/log\").start();",
          "note": "Плохо: Runtime.exec одной строкой. Хорошо: оболочка с литеральной командой."
        }
      ],
      "why": [
        "Если команда запускается через shell (`sh -c` в Java, `exec` в Node.js), ввод `example.com; rm -rf /` превращает вызов ping в выполнение произвольных команд на сервере. Даже без shell (`Runtime.exec(String)`) внешнее значение может подменить аргументы команды, например передать ключ `-f`. Компилятор видит обычные строки."
      ],
      "conditions": [
        "Java, запуск через оболочку: `new ProcessBuilder(...)`, `processBuilder.command(...)` или `Runtime.getRuntime().exec(...)` с массивом или списком, где первые элементы – оболочка и ключ команды: `\"sh\"`, `\"bash\"`, `\"/bin/sh\"`, `\"/bin/bash\"`, `\"zsh\"` с `\"-c\"`; `\"cmd\"`, `\"cmd.exe\"` с `\"/c\"`; `\"powershell\"`, `\"pwsh\"` с `\"-Command\"`. Строка команды после ключа содержит нелитеральную часть. Серьёзность HIGH.",
        "Java, без оболочки: `Runtime.getRuntime().exec(<строка>)`, где строка с нелитеральной частью передаётся одним аргументом. Java разбивает её по пробелам, и значение может подменить или добавить аргументы. Серьёзность MEDIUM.",
        "TS-бэкенд: `exec`, `execSync` из `child_process` с командой, где есть нелитеральная часть; `spawn`, `spawnSync`, `execFile`, `execFileSync` с опцией `shell: true` (или строкой-путём к оболочке) и нелитеральной частью в команде или аргументах. Серьёзность HIGH.",
        "Функция должна происходить из `child_process`: импорт `import { exec } from \"child_process\"` или `\"node:child_process\"`, `require(\"child_process\")`, обращение `child_process.exec`, `cp.exec`, переменная, которой присвоено `promisify(exec)`. Так отсекается `RegExp.prototype.exec` (`/\\d+/.exec(text)`).",
        "Для пунктов 1 и 3: если нелитеральная часть прослеживается до данных HTTP-запроса в том же методе, серьёзность CRITICAL."
      ],
      "key_formats": null,
      "except": [
        "Команда целиком из литералов и констант.",
        "`ProcessBuilder`, `execFile`, `spawn` с раздельными аргументами без оболочки. Значение передаётся одним аргументом и не разбирается оболочкой. Достаточность проверки значения (белый список) по спецификации оценивает LLM после MVP."
      ],
      "llm_role": "Оценивает происхождение значения и достаточность проверки перед вызовом (белый список, регулярное выражение).",
      "overlap": "",
      "recommendation": "Не запускайте оболочку. Передавайте программу и аргументы раздельно (ProcessBuilder со списком, execFile с массивом) и проверяйте значение по белому списку. Если есть библиотека для этой задачи, используйте её вместо внешней команды.",
      "limitations": "Наличие проверки по белому списку перед вызовом не оценивается"
    }
  },
  {
    "id": "SEC-007",
    "title": "Выход за пределы каталога (path traversal)",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "HIGH",
    "stage": 2,
    "cwe": [
      "CWE-22"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH.",
    "docs": {
      "what": [
        "Путь к файлу строится из внешних данных без проверки, что итоговый путь остаётся внутри допустимого каталога."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "@GetMapping(\"/files/{name}\")\npublic byte[] download(@PathVariable String name) throws IOException {\n    Path file = Paths.get(UPLOAD_DIR, name);\n    return Files.readAllBytes(file);\n}",
          "good": "@GetMapping(\"/files/{name}\")\npublic byte[] download(@PathVariable String name) throws IOException {\n    Path file = base.resolve(name).normalize();\n    if (!file.startsWith(base)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST);\n    return Files.readAllBytes(file);\n}",
          "note": "Плохо: имя файла из @PathVariable. Хорошо: нормализация и проверка префикса."
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "app.get(\"/files/:name\", (req, res) => {\n  const file = path.join(UPLOAD_DIR, req.params.name);\n  fs.createReadStream(file).pipe(res);\n});",
          "good": "app.get(\"/files/:name\", (req, res) => {\n  res.sendFile(path.join(UPLOAD_DIR, path.basename(req.params.name)));\n});",
          "note": "Плохо: path.join с req.params. Хорошо: path.basename."
        },
        {
          "platform": "Java",
          "bad": "void save(MultipartFile upload) throws IOException {\n    upload.transferTo(new File(uploadDir, upload.getOriginalFilename()));\n}",
          "good": "byte[] load(String reportName) throws IOException {\n    return Files.readAllBytes(Path.of(reportsDir, reportName + \".pdf\"));\n}",
          "note": "Плохо: имя загруженного файла. Хорошо: путь из конфигурации."
        }
      ],
      "why": [
        "Имя файла `../../etc/passwd` уводит чтение за пределы каталога загрузок и раскрывает любые файлы, доступные процессу. Код с конкатенацией пути отлично компилируется и работает на обычных именах."
      ],
      "conditions": [
        "Найдено построение пути или вызов файлового API: Java: `new File(...)`, `Paths.get(...)`, `Path.of(...)`, `<path>.resolve(...)`, `new FileInputStream(...)`, `new FileOutputStream(...)`, `new FileReader(...)`, `new FileWriter(...)`, `Files.*(...)` со строковым аргументом;; TS-бэкенд: первый аргумент `fs.readFile*`, `fs.writeFile*`, `fs.createReadStream`, `fs.createWriteStream`, `fs.promises.*`, `res.sendFile`, `res.download`. Если аргумент – переменная, проверяется выражение, которое ей присвоено в этом же методе (`path.join(...)`, `path.resolve(...)`, конкатенация, шаблонная строка).",
        "В пути есть нелитеральная часть, и она прослеживается до данных HTTP-запроса в том же методе (см. «Общие положения»). Отдельно источником считается имя загруженного файла: `file.getOriginalFilename()` у `MultipartFile`, `req.file.originalname` в multer.",
        "В методе до этого вызова нет проверки «нормализовать и сравнить с базовым каталогом»: Java – `normalize()`, `toRealPath()` или `getCanonicalPath()` вместе с `startsWith(...)`; TS – `path.resolve(...)` или `path.normalize(...)` вместе с `.startsWith(...)`.",
        "Серьёзность: HIGH."
      ],
      "key_formats": null,
      "except": [
        "Путь целиком литеральный или из констант.",
        "Нелитеральная часть не прослеживается до HTTP-запроса (например, `this.storageDir`, значение из `@Value`, `UUID.randomUUID()`, идентификатор из БД).",
        "Значение очищено: `path.basename(...)`, `FilenameUtils.getName(...)`, `Paths.get(x).getFileName()`.",
        "Есть проверка из пункта 3.",
        "`res.sendFile(name, { root: dir })`: Express с опцией `root` сам запрещает выход за каталог."
      ],
      "llm_role": "Оценивает происхождение значения и корректность проверки (нормализация и префикс).",
      "overlap": "",
      "recommendation": "Нормализуйте путь и проверьте, что он начинается с базового каталога: base.resolve(name).normalize() и startsWith(base) в Java, path.resolve(base, name) и startsWith(base + path.sep) в Node.js. Храните файлы под серверными идентификаторами, а не под именами из запроса.",
      "limitations": "Проверяются только значения, пришедшие из HTTP-запроса в том же методе"
    }
  },
  {
    "id": "SEC-008",
    "title": "Небезопасная десериализация (Java)",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "java"
    ],
    "default_severity": "HIGH",
    "stage": 3,
    "cwe": [
      "CWE-502"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH; MEDIUM, если источник потока не определён или валидатор Jackson не найден в файле.",
    "docs": {
      "what": [
        "Объекты читаются из недоверенного источника встроенной сериализацией Java (`ObjectInputStream`) либо включена небезопасная полиморфная десериализация в Jackson."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "@PostMapping(\"/import\")\npublic void importData(HttpServletRequest request) throws Exception {\n    ObjectInputStream in = new ObjectInputStream(request.getInputStream());\n    Settings s = (Settings) in.readObject();\n    apply(s);\n}",
          "good": "ObjectInputStream in = new ObjectInputStream(socket.getInputStream());\nin.setObjectInputFilter(ObjectInputFilter.Config.createFilter(\"com.example.dto.*;!*\"));\nMessage m = (Message) in.readObject();",
          "note": "Плохо: поток из HTTP-запроса. Хорошо: ObjectInputFilter установлен."
        },
        {
          "platform": "Java",
          "bad": "try (ObjectInputStream in = new ObjectInputStream(new FileInputStream(\"cache.bin\"))) {\n    return (Map<String, Object>) in.readObject();\n}",
          "good": "PolymorphicTypeValidator ptv = BasicPolymorphicTypeValidator.builder()\n        .allowIfSubType(\"com.example.events.\")\n        .build();\nmapper.activateDefaultTyping(ptv, ObjectMapper.DefaultTyping.NON_FINAL);",
          "note": "Плохо: поток из локального файла. Хорошо: Jackson с ограниченным валидатором."
        }
      ],
      "why": [
        "Специально подготовленный поток байт при десериализации может запустить цепочку вызовов и выполнить произвольный код на сервере. Это одна из самых известных категорий уязвимостей Java."
      ],
      "conditions": [
        "Вызов `readObject()` или `readUnshared()` у переменной типа `ObjectInputStream` (или у выражения `new ObjectInputStream(...)`).; HIGH, если поток создан из внешнего источника: в аргументе конструктора есть `getInputStream()`, `getReader()` у запроса, сокета или `MultipartFile`, `getBody()` сообщения очереди, либо переменная с именем, содержащим `request`, `socket`, `upload`, `multipart`, `message`, `payload`, `body`, либо параметр метода с аннотацией `@RequestBody`.; MEDIUM в остальных случаях (например, чтение из локального файла).",
        "Вызов `enableDefaultTyping(...)` у `ObjectMapper`: HIGH (метод не принимает ограничений по типам).",
        "Вызов `activateDefaultTyping(...)`: HIGH, если первый аргумент – `LaissezFaireSubtypeValidator.instance` или валидатор с `allowIfSubType(Object.class)`; MEDIUM, если первый аргумент – переменная или поле, чьё значение в файле не найдено. Если валидатор построен в этом файле через `BasicPolymorphicTypeValidator.builder()` с ограничением пакета или базового типа, замечания нет.",
        "`new XMLDecoder(...)`: HIGH.",
        "`xstream.fromXML(...)`: HIGH, если в файле нет ограничения типов (`allowTypes`, `allowTypesByWildcard`, `allowTypeHierarchy`, `addPermission(NoTypePermission.NONE)`) или есть `addPermission(AnyTypePermission.ANY)`."
      ],
      "key_formats": null,
      "except": [
        "У того же потока в методе вызывается `setObjectInputFilter(...)`.",
        "Валидатор Jackson ограничивает типы (пункт 3).",
        "XStream с ограничением типов (пункт 5).",
        "Тестовые файлы.",
        "Глобальный фильтр `ObjectInputFilter.Config.setSerialFilter(...)` в другом файле лексический анализатор не видит. В таком случае замечание подавляется комментарием `reviewer-ignore: SEC-008 глобальный фильтр`."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "",
      "recommendation": "Замените встроенную сериализацию на JSON или Protobuf с явным целевым типом. Если ObjectInputStream необходим, ограничьте классы через ObjectInputFilter. Для Jackson используйте BasicPolymorphicTypeValidator с разрешёнными пакетами, для XStream – allowTypes.",
      "limitations": "Глобальный фильтр сериализации из другого файла не учитывается"
    }
  },
  {
    "id": "SEC-009",
    "title": "Выполнение строки как кода: eval и new Function",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "HIGH",
    "stage": 3,
    "cwe": [
      "CWE-95"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH.",
    "docs": {
      "what": [
        "Строка, собранная из данных, исполняется как код через `eval`, `new Function` или строковый аргумент `setTimeout`."
      ],
      "examples": [
        {
          "platform": "TypeScript",
          "bad": "const data = eval(\"(\" + text + \")\");",
          "good": "const data = JSON.parse(text);",
          "note": ""
        }
      ],
      "why": [
        "Всё, что попадёт в строку, будет выполнено с правами приложения: на сервере это удалённое выполнение кода, в браузере это XSS. Компилятор не ограничивает содержимое строк."
      ],
      "conditions": [
        "Вызов `eval(...)` или `new Function(...)` с нелитеральным аргументом.",
        "`setTimeout` или `setInterval` со строкой первым аргументом.",
        "Если аргумент — строковый литерал, серьёзность понижается до INFO (антипаттерн, но не инъекция)."
      ],
      "key_formats": null,
      "except": [
        "Код в каталогах сборки и зависимостей (`node_modules`, `dist`, `build`): исключён из анализа по умолчанию."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "Дублирует `no-eval` и `no-new-func` (ESLint). Оставлено ради единого отчёта и объяснения на русском.",
      "recommendation": "Для разбора данных использовать `JSON.parse`. Для вычислений использовать специализированную библиотеку разбора выражений. Не исполнять строки как код."
    }
  },
  {
    "id": "SEC-010",
    "title": "Небезопасная настройка CORS",
    "category": "Security",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "HIGH",
    "stage": 3,
    "cwe": [
      "CWE-942"
    ],
    "severity_note": "Серьёзность по умолчанию HIGH; LOW для звёздочки вместе с credentials и для любого origin без credentials.",
    "docs": {
      "what": [
        "Сервер разрешает запросы с любого origin одновременно с передачей cookie и заголовков авторизации."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "@CrossOrigin(origins = \"*\", allowCredentials = \"true\")\n@RestController\npublic class PublicController { }",
          "good": "registry.addMapping(\"/api/**\")\n        .allowedOrigins(\"https://autoreview.example.ru\")\n        .allowCredentials(true);",
          "note": "Плохо: звёздочка и credentials. Хорошо: явный список origin."
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "app.use(cors({\n  origin: true,\n  credentials: true,\n}));",
          "good": "app.use(cors({ origin: process.env.CORS_ORIGIN, credentials: true }));",
          "note": "Плохо: origin: true и credentials. Хорошо: origin из переменной окружения."
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "app.use((req, res, next) => {\n  res.setHeader(\"Access-Control-Allow-Origin\", req.headers.origin ?? \"\");\n  res.setHeader(\"Access-Control-Allow-Credentials\", \"true\");\n  next();\n});",
          "good": "app.use(cors({\n  origin: (origin, cb) => cb(null, allowedOrigins.includes(origin)),\n  credentials: true,\n}));",
          "note": "Плохо: ручная установка заголовков. Хорошо: функция с проверкой по списку."
        }
      ],
      "why": [
        "Если сервер «отражает» любой Origin и разрешает `credentials`, браузер считает ответ разрешённым для любого сайта. Тогда вредоносный сайт может от имени вошедшего пользователя обращаться к вашему API и читать ответы. Такая настройка компилируется и работает у всех."
      ],
      "conditions": [
        "Java: одна цепочка вызовов у `CorsRegistry` (`registry.addMapping(...)...`), один объект `CorsConfiguration` в методе, одна аннотация `@CrossOrigin`, установка заголовков в одном методе.",
        "TS-бэкенд: один объектный литерал, переданный в `cors(...)`, или установка заголовков в одном обработчике.",
        "Любой origin «отражается»: Java: `allowedOriginPatterns(\"*\")`, `addAllowedOriginPattern(\"*\")`, `setAllowedOriginPatterns(List.of(\"*\"))`, `@CrossOrigin(originPatterns = \"*\")`; `setHeader` или `addHeader` для `Access-Control-Allow-Origin` со значением `request.getHeader(\"Origin\")`;; TS-бэкенд: `origin: true`; `origin` – функция, которая всегда вызывает колбэк с `true` или возвращает переданный origin; `res.setHeader(\"Access-Control-Allow-Origin\", req.headers.origin)` или `req.get(\"origin\")`.",
        "Включены credentials: `allowCredentials(true)`, `setAllowCredentials(true)`, `allowCredentials = \"true\"` в `@CrossOrigin`, заголовок `Access-Control-Allow-Credentials: true`; `credentials: true` в `cors`.",
        "Буквальная звёздочка: `allowedOrigins(\"*\")`, `addAllowedOrigin(\"*\")`, `@CrossOrigin(origins = \"*\")`, `@CrossOrigin` без атрибутов (по умолчанию разрешены все origin), заголовок `Access-Control-Allow-Origin: *`, `origin: \"*\"`, вызов `cors()` без аргументов.",
        "Любой origin вместе с credentials — HIGH",
        "Звёздочка вместе с credentials — LOW: ошибка конфигурации, а не уязвимость. Браузер не передаёт cookie при `*`, Spring выбрасывает IllegalArgumentException при старте",
        "Любой origin или звёздочка без credentials — LOW"
      ],
      "key_formats": null,
      "except": [
        "Явный список origin: `allowedOrigins(\"https://app.example.ru\")`, `origin: [\"https://app.example.ru\"]`.",
        "Шаблон с доменом: `allowedOriginPatterns(\"https://*.example.ru\")`, регулярное выражение `origin: /\\.example\\.ru$/`.",
        "Origin из конфигурации: `origin: process.env.CORS_ORIGIN`, `allowedOrigins(props.getOrigins())`. Значение в коде не видно, анализатор его не оценивает.",
        "Функция `origin`, которая сверяет значение со списком (`allowed.includes(origin)`)."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "",
      "recommendation": "Укажите явный список разрешённых origin. Не включайте credentials, если API не использует cookie или заголовок Authorization из браузера.",
      "limitations": "Origin из конфигурации и переменных окружения не оценивается"
    }
  },
  {
    "id": "REL-001",
    "title": "Пустой catch или потеря исключения",
    "category": "Reliability",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "cwe": [
      "CWE-390"
    ],
    "severity_note": "Серьёзность по умолчанию MEDIUM; LOW, если перехвачен узкий тип исключения Java и в блоке есть комментарий без префикса `ignore:`.",
    "docs": {
      "what": [
        "Исключение перехватывается, но не логируется, не преобразуется в осмысленный результат и не пробрасывается дальше. Ошибка фактически скрывается от вызывающего кода."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "try {\norderService.save(order);\n} catch (Exception e) {\n}",
          "good": "try {\norderService.save(order);\n} catch (Exception e) {\nlog.error(\"Order save failed: id={}\", order.getId(), e);\nthrow new IllegalStateException(\"Order save failed\", e);\n}",
          "note": ""
        },
        {
          "platform": "TypeScript (try / catch)",
          "bad": "try {\nawait api.save(order);\n} catch (e) {\n}",
          "good": "try {\nawait api.save(order);\n} catch (e) {\nlogger.error(\"Save failed\", e);\nthrow e;\n}",
          "note": ""
        },
        {
          "platform": "TypeScript (цепочка промиса)",
          "bad": "api.save(order).catch(() => {});",
          "good": "api.save(order).catch((e) => {\nlogger.error(\"Save failed\", e);\nnotifyUser(\"Не удалось сохранить заказ\");\n});",
          "note": ""
        }
      ],
      "why": [
        "Пользователь видит «успех», хотя операция не выполнена, а причина сбоя нигде не записана. Диагностика превращается в поиск иголки в стоге сена. Компилятор пустой catch нарушением не считает."
      ],
      "conditions": [
        "Блок `catch` пустой или содержит только комментарий.",
        "Блок `catch`, в котором переменная исключения не используется и нет ни `throw`, ни логирования (`log.*`, `logger.*`, `LOG.*`, `console.error`, `console.warn`), ни ответа с ошибкой (`res.status(5xx)`, `sendStatus(5xx)`), ни вызова обработчика ошибки (`next(...)` или функции, в имени которой есть error, fail, reject, report, notify, alert, toast).",
        "TypeScript: `.catch(() => {})`, `.catch(function () {})`, `.catch(noop)`."
      ],
      "key_formats": null,
      "except": [
        "В блоке есть комментарий, начинающийся с `ignore:` и содержащий причину.",
        "`InterruptedException` с `Thread.currentThread().interrupt()`.",
        "Перехвачен узкий тип исключения Java (не `Exception`, `Throwable`, `RuntimeException`, `Error`), и блок возвращает значение по умолчанию (`return 0;`)."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "Пустые блоки ловит ESLint (no-empty) и SpotBugs. Наша добавочная ценность: распознавание «неиспользованного исключения» и .catch(() => {}).",
      "recommendation": "Логировать ошибку с контекстом и пробросить её либо преобразовать в осмысленный результат. Если игнорирование намеренное, оставить комментарий ignore: с причиной. Логировать ошибку и сообщить пользователю либо пробросить её дальше.",
      "limitations": ""
    }
  },
  {
    "id": "REL-002",
    "title": "Отсутствие валидации входных данных",
    "category": "Reliability",
    "check_type": "llm",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "cwe": [
      "CWE-20"
    ],
    "severity_note": "",
    "docs": {
      "what": [
        "Проверка с помощью LLM: модель оценивает, проверены ли все поля входных данных, которые используются в обработчике."
      ],
      "examples": [],
      "why": [
        "Компилятор не знает бизнес-ограничений: пустой заголовок или скидка 150% для него допустимые значения. Некорректный ввод доходит до базы или до критичной логики и приводит к ошибкам уже во время работы. Забытая @Valid в Spring делает аннотации DTO бесполезными."
      ],
      "conditions": [
        "Анализатор выделяет обработчики с внешними данными: Java — параметры @RequestBody, @RequestParam, @PathVariable; TypeScript — req.body, req.query, req.params.",
        "Собирается контекст: DTO-класс или тип со всеми аннотациями (@NotNull, @NotBlank, @Size, @Min, @Pattern), наличие @Valid и @Validated, вызовы валидатора (schema.parse и safeParse из zod, validate из Joi, middleware express-validator), ручные проверки в начале метода.",
        "LLM оценивает, проверены ли по смыслу все поля, которые используются дальше: обязательность, длина, диапазон, формат, допустимые значения enum. Приведение as Type не считается проверкой.",
        "В отчёте перечисляются конкретные непроверенные поля."
      ],
      "key_formats": null,
      "except": [
        "Параметры, ограничение которых гарантирует сама типизация (@PathVariable Long id, UUID).",
        "Внутренние методы, недоступные из HTTP."
      ],
      "llm_role": "Основной исполнитель. Получает обработчик, DTO и найденные проверки. Возвращает список полей без нужных ограничений и уверенность. Цитаты полей проверяются по тексту файла.",
      "overlap": "",
      "recommendation": "Добавить декларативную валидацию (@Valid и Bean Validation в Java; zod или Joi в TypeScript) и ограничения по каждому полю DTO.",
      "limitations": "Требует включённой LLM на сервере"
    }
  },
  {
    "id": "REL-003",
    "title": "Неосвобождённые ресурсы",
    "category": "Reliability",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "MEDIUM",
    "stage": 2,
    "cwe": [
      "CWE-772"
    ],
    "severity_note": "",
    "docs": {
      "what": [
        "Создан ресурс, который необходимо закрыть (соединение с БД, поток, файл), но нет гарантированного освобождения на всех путях выполнения."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "Connection conn = dataSource.getConnection();\nPreparedStatement ps = conn.prepareStatement(\"SELECT id FROM users\");\nResultSet rs = ps.executeQuery();",
          "good": "try (Connection conn = dataSource.getConnection();\nPreparedStatement ps = conn.prepareStatement(\"SELECT id FROM users\");\nResultSet rs = ps.executeQuery()) {\n// работа с rs\n}",
          "note": ""
        },
        {
          "platform": "TypeScript (node-postgres)",
          "bad": "const client = await pool.connect();\nconst res = await client.query(\"SELECT id FROM users\");\nreturn res.rows;",
          "good": "const client = await pool.connect();\ntry {\nconst res = await client.query(\"SELECT id FROM users\");\nreturn res.rows;\n} finally {\nclient.release();\n}",
          "note": ""
        }
      ],
      "why": [
        "На малой нагрузке код работает, но при многократных вызовах соединения и дескрипторы накапливаются, пул исчерпывается, и приложение начинает зависать. Причину найти трудно, потому что она проявляется только под нагрузкой."
      ],
      "conditions": [
        "Java: локальная переменная типа `Connection`, `Statement`, `PreparedStatement`, `ResultSet`, потоков ввода-вывода (`InputStream`, `FileInputStream`, `BufferedReader` и т.д.), `Reader`, `Writer`, `Scanner`, `Socket`, `ZipFile`, `RandomAccessFile`, `FileChannel` создаётся через `new` или фабрику (`getConnection`, `prepareStatement`, `createStatement`, `executeQuery`, `openStream`, `newInputStream`, `getInputStream` и др.) вне заголовка `try (...)`.",
        "Переменная, объявленная через `var`, тоже проверяется, если её значение создаётся фабрикой из списка или через `new` одного из типов выше.",
        "После создания нет `close()` в `finally`.",
        "TS-бэкенд: `pool.connect()` без `client.release()` в `finally`; `fs.promises.open()` без `close()` в `finally`."
      ],
      "key_formats": null,
      "except": [
        "Ресурс создан в заголовке `try (...)` (try-with-resources).",
        "`close()` или `release()` вызывается в `finally`.",
        "Передача владения: ресурс возвращается из метода, присваивается полю или другой переменной, передаётся целиком в другой вызов.",
        "Ресурсом управляет контейнер: `JdbcTemplate`, `EntityManager`, `DataSource` не создаются вручную."
      ],
      "llm_role": "Разбирает неочевидные случаи передачи владения (ресурс передан в другой метод, закрывается в колбэке) и подтверждает или отклоняет найденное место.",
      "overlap": "",
      "recommendation": "Использовать try-with-resources. Освобождать ресурс в finally: client.release() или filehandle.close().",
      "limitations": "Передача ресурса в другой метод считается сменой владельца"
    }
  },
  {
    "id": "REL-004",
    "title": "Подписки и эффекты без очистки",
    "category": "Reliability",
    "check_type": "static",
    "platforms": [
      "react",
      "angular"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "cwe": [
      "CWE-401"
    ],
    "severity_note": "",
    "docs": {
      "what": [
        "Компонент запускает таймер, слушатель или подписку на долгоживущий источник, но не отменяет её при уничтожении компонента."
      ],
      "examples": [
        {
          "platform": "React",
          "bad": "useEffect(() => {\nconst id = setInterval(() => setTick(t => t + 1), 1000);\n}, []);",
          "good": "useEffect(() => {\nconst id = setInterval(() => setTick(t => t + 1), 1000);\nreturn () => clearInterval(id);\n}, []);",
          "note": ""
        },
        {
          "platform": "Angular (16+)",
          "bad": "ngOnInit() {\ninterval(1000).subscribe(n => this.counter = n);\n}",
          "good": "private destroyRef = inject(DestroyRef);\n\nngOnInit() {\ninterval(1000)\n.pipe(takeUntilDestroyed(this.destroyRef))\n.subscribe(n => this.counter = n);\n}",
          "note": ""
        }
      ],
      "why": [
        "После ухода со страницы таймер и подписка продолжают работать, обновляют уничтоженный компонент и удерживают его в памяти. При каждом входе на страницу создаётся ещё один экземпляр, и приложение постепенно замедляется. Компилятор такой код принимает."
      ],
      "conditions": [
        "React: в колбэке `useEffect` или `useLayoutEffect` есть `setInterval`, `addEventListener`, `new WebSocket`, `new EventSource`, `.subscribe(`, `.observe(`, и колбэк не возвращает функцию очистки с парной операцией (`clearInterval`, `removeEventListener`, `close`, `unsubscribe`, `disconnect` или `unobserve`).",
        "Angular: в классе с `@Component` или `@Directive` вызывается `.subscribe(` на долгоживущем потоке: `interval(...)`, `timer(...)`, `fromEvent(...)`, `new Subject/BehaviorSubject/ReplaySubject`, `store.select(...)`, `valueChanges`, `router.events`, либо на поле, которому в этом файле присвоен такой поток (`tick$ = interval(1000)`).",
        "Angular: в цепочке нет `takeUntil`, `takeUntilDestroyed`, `take(...)`, `first(...)`, и подписка не отменяется в `ngOnDestroy`."
      ],
      "key_formats": null,
      "except": [
        "React: эффект возвращает функцию очистки с парной операцией.",
        "React: эффект возвращает переменную (`return unsubscribe;`). Что в ней, анализатор не знает, поэтому замечания нет.",
        "Angular: подписка сохранена в поле (`this.sub = ...subscribe(...)`) или добавлена в `Subscription` (`this.subs.add(...)`), и в `ngOnDestroy` вызывается `unsubscribe()` у этого поля.",
        "Angular: HTTP-запросы (`this.http.get(...)`): они завершаются сами.",
        "Angular: сервисы (классы без `@Component`/`@Directive`)."
      ],
      "llm_role": "Определяет, завершается ли источник сам (HTTP, of()) и есть ли отмена нестандартным способом. Отсекает ложные срабатывания на HttpClient.",
      "overlap": "",
      "recommendation": "Вернуть из эффекта функцию очистки с `<clearInterval | removeEventListener | close | unsubscribe | disconnect>`. Использовать takeUntilDestroyed(this.destroyRef), async-пайп или отписку в ngOnDestroy.",
      "limitations": "Нестандартная отписка (базовый класс) не распознаётся"
    }
  },
  {
    "id": "REL-005",
    "title": "Забытый await (floating promise)",
    "category": "Reliability",
    "check_type": "static",
    "platforms": [
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "MEDIUM",
    "stage": 2,
    "cwe": [],
    "severity_note": "",
    "docs": {
      "what": [
        "Асинхронная операция запущена, но её результат не ожидается и ошибки не обрабатываются."
      ],
      "examples": [
        {
          "platform": "TypeScript",
          "bad": "async function saveOrder(order: Order) {\nrepository.save(order);\nreturn { status: \"saved\" };\n}",
          "good": "async function saveOrder(order: Order) {\nawait repository.save(order);\nreturn { status: \"saved\" };\n}",
          "note": ""
        },
        {
          "platform": "TypeScript (forEach)",
          "bad": "items.forEach(async (item) => {\nawait repository.save(item);\n});",
          "good": "await Promise.all(items.map((item) => repository.save(item)));",
          "note": ""
        }
      ],
      "why": [
        "Функция возвращает «saved», не дождавшись сохранения. Если сохранение упадёт, ошибка уйдёт в необработанное отклонение промиса, а начиная с Node.js 15 это завершает процесс. forEach не ждёт асинхронные колбэки вообще."
      ],
      "conditions": [
        "Отдельным оператором (не в выражении) вызывается: функция или метод, объявленные `async` в этом же файле (в том числе `this.method()`); `fetch(...)`; `Promise.all`, `Promise.allSettled`, `Promise.race`, `Promise.any`.",
        "Вызов не ожидается через `await`, не возвращается, не присваивается, не помечен `void`, и в цепочке после него нет обработки ошибки.",
        "Цепочка только из `.then(onFulfilled)` и `.finally(...)` ошибку не обрабатывает: замечание остаётся.",
        "Отдельный случай: `array.forEach(async ...)`."
      ],
      "key_formats": null,
      "except": [
        "`await`, `return`, присваивание (`const p = save()`), передача аргументом (`Promise.all([save()])`).",
        "`void fireAndForget()`: явное намерение.",
        "В цепочке есть `.catch(...)` или `.then(onFulfilled, onRejected)`.",
        "Angular: `this.router.navigate(...)`, `navigateByUrl(...)`. Это методы из импортированного класса, анализатор их не проверяет.",
        "Промисы из функций, импортированных из других файлов: без информации о типах они не распознаются."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "Дублирует @typescript-eslint/no-floating-promises. Оставлено ради единого отчёта; реализуется по типам, а не по шаблону.",
      "recommendation": "Использовать await Promise.all(items.map(...)) или цикл for...of с await. Добавить await, вернуть промис или явно обработать ошибку через .catch; для явного «запустить и забыть",
      "limitations": "Промисы из импортированных функций не находятся"
    }
  },
  {
    "id": "REL-006",
    "title": "Небезопасное разыменование значения, которого может не быть",
    "category": "Reliability",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "MEDIUM",
    "stage": 2,
    "cwe": [
      "CWE-476 (близкое по смыслу)"
    ],
    "severity_note": "",
    "docs": {
      "what": [
        "Значение, которого может не быть, используется без проверки: Optional.get() в Java или оператор ! (non-null assertion) на данных извне в TypeScript."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "User user = userRepository.findById(id).get();",
          "good": "User user = userRepository.findById(id)\n.orElseThrow(() -> new NotFoundException(\"User \" + id));",
          "note": ""
        },
        {
          "platform": "TypeScript",
          "bad": "const session = sessions.get(req.cookies.sid)!;\nconst userId = session.userId;",
          "good": "const session = sessions.get(req.cookies.sid);\nif (!session) return res.sendStatus(401);\nconst userId = session.userId;",
          "note": "sessions имеет тип Map<string, Session>, поэтому sessions.get(...) возвращает Session | undefined. Оператор ! заставляет компилятор «поверить», что сессия есть, хотя клиент может прислать любой идентификатор."
        }
      ],
      "why": [
        "Optional.get() без проверки бросает NoSuchElementException там, где нужно вернуть осмысленную ошибку. Оператор ! отключает проверку компилятора TypeScript и превращает возможный undefined в падение во время работы."
      ],
      "conditions": [
        "Java: `.get()`, `.getAsInt()`, `.getAsLong()`, `.getAsDouble()` сразу после вызова `find...(...)`, `max`, `min`, `average`, `reduce`, `Optional.ofNullable(...)`.",
        "Java: `.get()` у переменной, объявленной в файле как `Optional`, `OptionalInt`, `OptionalLong`, `OptionalDouble`, если выше в методе нет `isPresent()` или `isEmpty()` у этой переменной.",
        "TypeScript: оператор `!` сразу после `map.get(key)`, `find(...)`, `findLast(...)`, `querySelector(...)`, `getElementById(...)`, `getItem(...)`, `closest(...)`."
      ],
      "key_formats": null,
      "except": [
        "Java: `get()` после проверки `isPresent()` / `isEmpty()`; `get()` у `AtomicReference`, `ThreadLocal`, `Supplier`, `Map` и других не-Optional.",
        "TypeScript: точка входа React `createRoot(document.getElementById(\"root\")!)`.",
        "TypeScript: объявление `@ViewChild(...) el!: ElementRef` (это не оператор `!`); сравнения `!=`, `!==`.",
        "TypeScript: значения типа `any` без вызова из списка (например, `req.body.x!`): это зона REL-002."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "Пересекается с Sonar (Optional) и @typescript-eslint/no-non-null-assertion.",
      "recommendation": "Использовать orElseThrow с осмысленным исключением, orElse или ifPresent. Проверить значение явно и вернуть осмысленную ошибку (например, ответ 4xx) вместо !.",
      "limitations": "TypeScript проверяется по списку вызовов, а не по типу"
    }
  },
  {
    "id": "REL-007",
    "title": "Сравнение строк через == (Java)",
    "category": "Reliability",
    "check_type": "static",
    "platforms": [
      "java"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "cwe": [
      "CWE-597"
    ],
    "severity_note": "",
    "docs": {
      "what": [
        "Строки сравниваются оператором == или !=, который сравнивает ссылки, а не содержимое."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "if (role == \"ADMIN\") {\ngrantAccess();\n}",
          "good": "if (\"ADMIN\".equals(role)) {\ngrantAccess();\n}",
          "note": ""
        }
      ],
      "why": [
        "Строки из ввода или базы данных — разные объекты, и == даст false, даже если текст совпадает. Со строковыми литералами == иногда работает благодаря интернированию, поэтому ошибка плавающая: тесты проходят, а в проде доступ не выдаётся или, наоборот, выдаётся неверно."
      ],
      "conditions": [
        "Оператор `==` или `!=`, где хотя бы один операнд: строковый литерал в двойных кавычках; переменная, параметр или поле, объявленные в этом файле с типом `String`; вызов метода этого файла с возвращаемым типом `String` (`role() == ADMIN`, `x == this.role()`)."
      ],
      "key_formats": null,
      "except": [
        "Сравнение с `null`.",
        "`char`-литералы (`c == 'a'`), числа, значения enum.",
        "Строки из полей и методов других классов, если второй операнд не строковый литерал: их тип в файле не виден."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "Ловит SpotBugs (ES_COMPARING_STRINGS_WITH_EQ) и Sonar. Оставлено ради единого отчёта и как простое правило для первого этапа.",
      "recommendation": "Использовать .equals(): \"ADMIN\".equals(role) или Objects.equals(a, b).",
      "limitations": "Типы из других файлов не видны"
    }
  },
  {
    "id": "PERF-001",
    "title": "Запрос к базе данных внутри цикла",
    "category": "Performance",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "cwe": [],
    "severity_note": "Серьёзность по умолчанию MEDIUM; LOW, если запрос не зависит от элемента цикла.",
    "docs": {
      "what": [
        "Отдельный запрос к БД для каждого элемента цикла (N+1).",
        "В цикле вызывается репозиторий Spring Data, EntityManager, JdbcTemplate, Statement или `pool.query`. MEDIUM, если запрос зависит от элемента, LOW, если нет"
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "for (Long userId : userIds) {\n    User user = userRepository.findById(userId).orElseThrow();\n    names.add(user.getName());\n}",
          "good": "List<User> users = userRepository.findAllById(userIds);\nusers.forEach(u -> names.add(u.getName()));",
          "note": "Плохо: findById в for-each. Хорошо: пакетная выборка."
        },
        {
          "platform": "Java",
          "bad": "for (Order order : orders) {\n    Settings s = settingsRepository.findByCode(\"DEFAULT\");\n    order.applyLimits(s);\n}",
          "good": "int page = 0;\nPage<Order> batch;\ndo {\n    batch = orderRepository.findByStatus(Status.NEW, PageRequest.of(page++, 500));\n    process(batch.getContent());\n} while (batch.hasNext());",
          "note": "Плохо: запрос не зависит от элемента. Хорошо: пагинация."
        }
      ],
      "why": [
        "Каждый запрос идёт к базе по сети. Для 500 элементов цикл делает 500 запросов там, где хватило бы одного, и время ответа растёт вместе с объёмом данных. На тестовой базе из пяти записей проблему не видно, она проявляется на рабочих данных."
      ],
      "conditions": [
        "В теле цикла есть обращение к БД: Java, Spring Data: вызов у переменной, поля или параметра, чей тип в этом файле заканчивается на `Repository` или `Repo`, либо имя заканчивается на `Repository` или `Repo`, методов `find*`, `exists*`, `count*`, `getById`;; Java, JPA: `find`, `createQuery`, `createNativeQuery`, `createNamedQuery` у `EntityManager` (тип в файле или имя `entityManager`, `em`);; Java, JDBC: `query*`, `update`, `batchUpdate` у `JdbcTemplate` и `NamedParameterJdbcTemplate` (тип в файле или имя `jdbcTemplate`, `jdbc`); `execute`, `executeQuery`, `executeUpdate` у переменной типа `Statement`, `PreparedStatement`, `CallableStatement`;; TS-бэкенд, node-postgres: `query` у `pool`, `client`, `db`, `conn`, `connection` или у переменной, созданной через `new Pool(...)`, `new Client(...)`, `pool.connect()`.",
        "Серьёзность MEDIUM, если в аргументах вызова есть переменная цикла или переменная, объявленная в теле цикла. Иначе LOW: запрос на каждой итерации возвращает одно и то же, и его можно просто вынести из цикла.",
        "`Promise.all(ids.map((id) => pool.query(...)))` тоже даёт замечание: запросы идут параллельно, но их по-прежнему столько же, сколько элементов, и они занимают соединения пула."
      ],
      "key_formats": null,
      "except": [
        "Малый фиксированный цикл (не больше 3 итераций).",
        "Пагинация: цикл `while` или `do ... while`, у которого в аргументах запроса есть переменная с именем, содержащим `page`, `offset`, `cursor`, `after`, `pageable` или `lastId` (без учёта регистра). В спецификации это решает LLM, здесь предлагается правило по именам.",
        "Пакетные методы вне цикла: `findAllById`, `WHERE id = ANY($1)`.",
        "Запрос в методе, который вызывается из цикла (глубина 1 по спецификации). В MVP не проверяется."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "",
      "recommendation": "MEDIUM: Соберите идентификаторы и выполните один запрос: findAllById в Spring Data, WHERE id = ANY($1) в node-postgres. Затем работайте с результатом через Map по идентификатору. LOW: Выполните запрос один раз перед циклом и используйте результат внутри цикла.",
      "limitations": "Запросы в методах, вызванных из цикла, не находятся. Пагинация распознаётся по именам переменных"
    }
  },
  {
    "id": "PERF-002",
    "title": "Блокирующий вызов в асинхронном контексте",
    "category": "Performance",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend"
    ],
    "default_severity": "MEDIUM",
    "stage": 2,
    "cwe": [],
    "severity_note": "Серьёзность MEDIUM.",
    "docs": {
      "what": [
        "Блокирующий вызов там, где поток не должен ждать.",
        "`.block()`, `.join()`, `Future.get()`, `Thread.sleep` в методах WebFlux и колбэках CompletableFuture; `fs.*Sync`, `execSync`, `hashSync` в async-функциях и обработчиках Express"
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "@GetMapping(\"/users/{id}\")\npublic Mono<User> get(@PathVariable Long id) {\n    User user = userClient.fetchUser(id).block();\n    return Mono.just(user);\n}",
          "good": "public Mono<byte[]> pdf(Long id) {\n    return Mono.fromCallable(() -> legacyPdfService.render(id).get())\n               .subscribeOn(Schedulers.boundedElastic());\n}",
          "note": "Плохо: block() в WebFlux. Хорошо: fromCallable с boundedElastic."
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "app.get(\"/report\", async (req, res) => {\n  const data = fs.readFileSync(\"./big-report.json\", \"utf8\");\n  res.send(data);\n});",
          "good": "app.get(\"/report\", async (req, res) => {\n  const data = await fs.promises.readFile(\"./big-report.json\", \"utf8\");\n  res.send(data);\n});",
          "note": "Плохо: readFileSync в обработчике. Хорошо: асинхронная версия."
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "import bcrypt from \"bcrypt\";\n\nexport async function register(email: string, password: string) {\n  const hash = bcrypt.hashSync(password, 12);\n  await users.insert(email, hash);\n}",
          "good": "const config = JSON.parse(fs.readFileSync(\"./config.json\", \"utf8\"));\n\nexport function port() {\n  return config.port;\n}",
          "note": "Плохо: hashSync в async-функции. Хорошо: чтение конфигурации при старте."
        }
      ],
      "why": [
        "Реактивный сервер и Node.js обслуживают много запросов небольшим числом потоков. Блокирующий вызов занимает такой поток целиком: пока операция не закончится, остальные запросы ждут, и под нагрузкой сервис перестаёт отвечать."
      ],
      "conditions": [
        "Java, асинхронный контекст: тело метода, чей тип возврата `Mono<...>`, `Flux<...>`, `Mono` или `Flux`, включая лямбды внутри него;; лямбды в `thenApply`, `thenAccept`, `thenCompose`, `thenRun`, `thenCombine`, `whenComplete`, `handle` у CompletableFuture.",
        "Java, блокирующие вызовы: `.block()`, `.block(<таймаут>)`, `.blockFirst()`, `.blockLast()`, `.toFuture().join()`, `.join()` без аргументов, `.get()` и `.get(<таймаут>)` у переменной, объявленной в файле как `Future` или `CompletableFuture`, `Thread.sleep(...)`.",
        "TS-бэкенд, асинхронный контекст: `async function`, `async`-метод, `async`-стрелочная функция, а также любой колбэк, переданный в `app.get`, `app.post`, `app.put`, `app.patch`, `app.delete`, `app.all`, `app.use` и то же у `router`.",
        "TS-бэкенд, синхронные вызовы: `fs.*Sync`, `child_process.execSync`, `spawnSync`, `execFileSync`, `crypto.pbkdf2Sync`, `crypto.scryptSync`, `zlib.*Sync`, `bcrypt.hashSync`, `bcrypt.compareSync`. Распознаются обращения через модуль (`fs.readFileSync`, `cp.execSync`) и функции, импортированные из этих модулей по имени (`import { readFileSync } from \"node:fs\"`)."
      ],
      "key_formats": null,
      "except": [
        "Код верхнего уровня модуля и `main`: инициализация при старте.",
        "Скрипты и утилиты: файлы с первой строкой `#!`, файлы в каталогах `scripts`, `bin`, `tools`, конфигурации сборки (`*.config.ts`).",
        "Тестовые файлы.",
        "Java: блокирующий код внутри `Mono.fromCallable(...)` или `Mono.fromRunnable(...)`, если в той же цепочке есть `.subscribeOn(Schedulers.boundedElastic())`. Это рекомендуемый способ вызвать блокирующую библиотеку из WebFlux.",
        "Java: `supplyAsync` и `runAsync` с явным пулом потоков вторым аргументом."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "",
      "recommendation": "Java: возвращайте Mono или Flux и комбинируйте их через flatMap, блокирующие библиотеки вызывайте через Mono.fromCallable с subscribeOn(Schedulers.boundedElastic()). TypeScript: используйте асинхронные версии API (fs.promises.*, bcrypt.hash) с await.",
      "limitations": "Код запуска и скрипты сборки не проверяются"
    }
  },
  {
    "id": "PERF-003",
    "title": "Вложенный subscribe в RxJS",
    "category": "Performance",
    "check_type": "static",
    "platforms": [
      "angular"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "cwe": [],
    "severity_note": "Серьёзность по умолчанию MEDIUM; LOW, если внутренний поток не зависит от значения внешнего.",
    "docs": {
      "what": [
        "Подписка внутри подписки RxJS.",
        "`.subscribe` внутри колбэка другого `.subscribe` в Angular. MEDIUM, если внутренний поток зависит от внешнего значения"
      ],
      "examples": [
        {
          "platform": "Angular",
          "bad": "ngOnInit(): void {\n  this.route.params.subscribe((params) => {\n    this.userService.getUser(params[\"id\"]).subscribe((user) => {\n      this.user = user;\n    });\n  });\n}",
          "good": "this.route.params\n  .pipe(switchMap((params) => this.userService.getUser(params[\"id\"])))\n  .subscribe((user) => (this.user = user));",
          "note": "Плохо: параметр маршрута во внутреннем запросе. Хорошо: switchMap."
        },
        {
          "platform": "Angular",
          "bad": "this.auth.user$.subscribe(() => {\n  this.settings.load().subscribe((s) => (this.settings = s));\n});",
          "good": "this.config$.subscribe((cfg) => {\n  setTimeout(() => this.api.ping(cfg.url).subscribe(), 5000);\n});",
          "note": "Плохо: внутренний поток не зависит от внешнего. Хорошо: подписка в обработчике таймера."
        }
      ],
      "why": [
        "Внутренняя подписка живёт отдельно от внешней. Когда внешний поток выдаёт новое значение, старый запрос не отменяется, и его поздний ответ может перезаписать актуальные данные. Ошибки внутреннего потока тоже не попадают в общий обработчик."
      ],
      "conditions": [
        "Вызов `.subscribe(...)` находится внутри колбэка другого `.subscribe(...)`: стрелочной функции, `function` или объекта наблюдателя `{ next, error, complete }`.",
        "Серьёзность MEDIUM, если во внутреннем вызове (в выражении перед `.subscribe` или в его аргументах) используется параметр колбэка внешнего `subscribe` или переменная, объявленная в этом колбэке.",
        "Иначе LOW.",
        "Проверяются все файлы платформы Angular, не только компоненты: вложенные подписки встречаются и в сервисах."
      ],
      "key_formats": null,
      "except": [
        "Внутренний `subscribe` находится в обработчике, не связанном с потоком: колбэк `addEventListener`, `setTimeout`, `setInterval`, `requestAnimationFrame`, вложенный между внешним и внутренним `subscribe`.",
        "Внутренний `subscribe` в методе, который вызывается из колбэка. Такой случай лексически не виден.",
        "Операторы `switchMap`, `mergeMap`, `concatMap`, `exhaustMap` внутри `pipe` без вложенного `subscribe`."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "",
      "recommendation": "Объедините потоки операторами в pipe: switchMap отменяет предыдущий запрос, mergeMap выполняет параллельно, concatMap по очереди; для независимых потоков используйте forkJoin или combineLatest. Подписывайтесь один раз.",
      "limitations": "Подписки в методах, вызванных из колбэка, не находятся"
    }
  },
  {
    "id": "PERF-004",
    "title": "Линейный поиск по коллекции внутри цикла",
    "category": "Performance",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "MEDIUM",
    "stage": 3,
    "cwe": [],
    "severity_note": "Серьёзность MEDIUM.",
    "docs": {
      "what": [
        "Поиск по списку на каждой итерации цикла.",
        "`contains`, `indexOf`, `includes`, `find`, `some` по списку или массиву внутри цикла"
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "List<Long> blockedIds = blockedUserRepository.findAllIds();\nfor (Order order : orders) {\n    if (blockedIds.contains(order.getUserId())) {\n        order.reject();\n    }\n}",
          "good": "Set<Long> blockedIds = new HashSet<>(blockedUserRepository.findAllIds());\nfor (Order order : orders) {\n    if (blockedIds.contains(order.getUserId())) order.reject();\n}",
          "note": "Плохо: List.contains в for-each. Хорошо: поиск по Set."
        },
        {
          "platform": "TypeScript",
          "bad": "const blockedIds: string[] = await loadBlocked();\nconst rejected = orders.filter((o) => blockedIds.includes(o.userId));",
          "good": "for (const doc of docs) {\n  if ([\"draft\", \"review\"].includes(doc.status)) pending.push(doc);\n}",
          "note": "Плохо: includes в filter. Хорошо: маленький литерал."
        }
      ],
      "why": [
        "Поиск по списку перебирает элементы по одному. Внутри цикла число сравнений равно произведению размеров коллекций: для двух коллекций по 10 000 элементов это до 100 млн сравнений. Set или Map находят элемент за одно обращение."
      ],
      "conditions": [
        "В теле цикла, включая колбэк итерационного метода, вызывается линейный поиск: Java: `contains`, `indexOf`, `lastIndexOf`, `remove(<объект>)` у списка; `Collections.frequency(<список>, ...)`;; TypeScript: `includes`, `indexOf`, `lastIndexOf`, `find`, `findIndex`, `some` у массива.",
        "Коллекция, по которой идёт поиск, – список или массив, и это видно в том же файле: Java: объявление с типом `List<...>`, `ArrayList<...>`, `LinkedList<...>` или инициализатор `new ArrayList<>(...)`, `new LinkedList<>(...)`, `Arrays.asList(...)`, `List.of(...)`, `.toList()`, `.collect(Collectors.toList())`;; TypeScript: тип `T[]`, `Array<T>`, `ReadonlyArray<T>` или инициализатор `[...]`, `Array.from(...)`, `Object.keys(...)`, `Object.values(...)`, результат `.map(...)`, `.filter(...)`, `.slice(...)`.",
        "Коллекция объявлена вне цикла и не является коллекцией, которую этот цикл обходит.",
        "Если тип коллекции определить нельзя (поле из другого класса, результат метода без объявленного типа, `var` с неизвестным инициализатором), правило не срабатывает. Так исключаются ложные срабатывания на строках: `name.includes(\"x\")` и `text.indexOf(\":\")` у строки не являются поиском по коллекции."
      ],
      "key_formats": null,
      "except": [
        "Коллекция поиска – литерал не больше чем из 10 элементов: `[\"draft\", \"review\"].includes(status)`, `List.of(\"A\", \"B\").contains(x)`, а также переменная, объявленная таким литералом.",
        "Малый фиксированный цикл (не больше 10 итераций).",
        "Поиск по `Set` или `Map` (`contains`, `has`, `get`, `containsKey`)."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "",
      "recommendation": "Перед циклом постройте Set (для проверки наличия) или Map по ключу (для поиска объекта) и используйте внутри цикла contains, has или get.",
      "limitations": "Тип коллекции должен быть виден в том же файле"
    }
  },
  {
    "id": "PERF-005",
    "title": "Повторное дорогое вычисление внутри цикла",
    "category": "Performance",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "LOW",
    "stage": 3,
    "cwe": [],
    "severity_note": "Серьёзность LOW.",
    "docs": {
      "what": [
        "Одинаковое дорогое вычисление на каждой итерации.",
        "Компиляция регулярного выражения, создание форматтера, `JSON.parse` одной строки, сортировка неизменного массива в цикле"
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "for (String line : lines) {\n    if (line.matches(\"\\\\d{4}-\\\\d{2}-\\\\d{2}\")) {\n        dates.add(line);\n    }\n}",
          "good": "Pattern datePattern = Pattern.compile(\"\\\\d{4}-\\\\d{2}-\\\\d{2}\");\nfor (String line : lines) {\n    if (datePattern.matcher(line).matches()) dates.add(line);\n}",
          "note": "Плохо: String.matches с литералом. Хорошо: скомпилированный Pattern."
        },
        {
          "platform": "TypeScript",
          "bad": "for (const row of rows) {\n  const config = JSON.parse(configText);\n  row.currency = config.currency;\n}",
          "good": "for (const msg of messages) {\n  handle(JSON.parse(msg.body));\n}",
          "note": "Плохо: JSON.parse одной и той же строки. Хорошо: разбирается строка из итерации."
        }
      ],
      "why": [
        "Компиляция регулярного выражения, создание форматтера или разбор JSON стоят заметно больше обычной операции. Если аргумент не меняется, цикл повторяет одну и ту же работу на каждой итерации."
      ],
      "conditions": [
        "В теле цикла вызывается дорогая операция:",
        "Java: `Pattern.compile(p)`, значение `p`",
        "Java: `s.matches(p)`, `s.replaceAll(p, r)`, `s.replaceFirst(p, r)`, значение `p`",
        "Java: `s.split(p)`, если `p` – литерал длиннее одного символа, значение `p`",
        "Java: `DateTimeFormatter.ofPattern(f)`, `new SimpleDateFormat(f)`, `new DecimalFormat(f)`, значение `f`",
        "Java: `new ObjectMapper()`, `new Gson()` (результат всегда одинаков)",
        "Java: `MessageDigest.getInstance(a)`, `Cipher.getInstance(a)`, значение `a`",
        "TypeScript: `new RegExp(p, flags)`, значение `p`",
        "TypeScript: `JSON.parse(x)`, `JSON.stringify(x)`, `structuredClone(x)`, значение `x`",
        "TypeScript: `arr.sort(...)`, `arr.toSorted(...)`, значение `arr`",
        "TypeScript: `new Intl.NumberFormat(...)`, `new Intl.DateTimeFormat(...)`, `new Intl.Collator(...)`, все аргументы",
        "Аргумент операции не зависит от итерации: это литерал, константа или переменная, объявленная вне цикла и не изменяемая в нём. Изменением считается присваивание (`=`, `+=`), `++`/`--`, а для массивов и объектов также `push`, `pop`, `splice`, `shift`, `unshift`, присваивание элементу или свойству (`arr[i] =`, `obj.x =`)."
      ],
      "key_formats": null,
      "except": [
        "Аргумент зависит от итерации: переменная цикла, переменная из тела цикла или изменяемая в цикле.",
        "Малый фиксированный цикл (не больше 10 итераций).",
        "`Matcher.matches()` без аргументов, `Pattern` из поля: уже скомпилированный шаблон.",
        "Литерал регулярного выражения `/.../` в TypeScript: движок компилирует его один раз."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "",
      "recommendation": "Выполните вычисление один раз перед циклом и переиспользуйте результат: скомпилированный Pattern, готовый форматтер, разобранный объект, отсортированный массив. В Java неизменяемые значения уровня класса вынесите в поля private static final.",
      "limitations": "Список операций фиксирован, пользователь его не меняет"
    }
  },
  {
    "id": "PERF-006",
    "title": "Конкатенация строк в цикле",
    "category": "Performance",
    "check_type": "static",
    "platforms": [
      "java"
    ],
    "default_severity": "LOW",
    "stage": 3,
    "cwe": [],
    "severity_note": "Серьёзность LOW.",
    "docs": {
      "what": [
        "Строка накапливается через += в цикле (Java).",
        "`s += ...` или `s = s + ...` для String, объявленной вне цикла"
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "String csv = \"\";\nfor (User user : users) {\n    csv += user.getName() + \";\";\n}",
          "good": "StringBuilder csv = new StringBuilder();\nfor (User user : users) {\n    csv.append(user.getName()).append(';');\n}",
          "note": "Плохо: += в for-each. Хорошо: StringBuilder."
        },
        {
          "platform": "Java",
          "bad": "String report = header;\nwhile (it.hasNext()) {\n    Row r = it.next();\n    report = report + r.title();\n    report += \"\\n\";\n}",
          "good": "for (User user : users) {\n    String line = user.getFirstName();\n    line += \" \" + user.getLastName();\n    lines.add(line);\n}",
          "note": "Плохо: s = s + ... в while, две строки. Хорошо: переменная внутри цикла."
        }
      ],
      "why": [
        "Строка в Java неизменяема: каждая конкатенация создаёт новую строку и копирует в неё всё накопленное. В цикле время растёт квадратично от длины результата."
      ],
      "conditions": [
        "Переменная объявлена с типом `String` вне цикла: локальная переменная того же метода или поле класса.",
        "В теле цикла ей присваивается результат конкатенации с её же значением: `s += ...` или `s = s + ...`."
      ],
      "key_formats": null,
      "except": [
        "Малый фиксированный цикл (не больше 10 итераций).",
        "Переменная объявлена внутри цикла.",
        "Используется `StringBuilder`, `StringJoiner`, `String.join`, `Collectors.joining`."
      ],
      "llm_role": "Только объяснение и патч. Решение принимает анализатор.",
      "overlap": "",
      "recommendation": "Используйте StringBuilder; для объединения коллекции через разделитель – String.join или Collectors.joining.",
      "limitations": "Только Java"
    }
  },
  {
    "id": "MNT-001",
    "title": "Высокая цикломатическая сложность",
    "category": "Maintainability",
    "check_type": "static",
    "platforms": [
      "java",
      "ts_backend",
      "react",
      "angular"
    ],
    "default_severity": "LOW",
    "stage": 1,
    "cwe": [],
    "severity_note": "LOW при сложности 11–15, MEDIUM от 16; для функциональных компонентов React пороги на 5 выше.",
    "docs": {
      "what": [
        "Метод содержит слишком много независимых ветвлений, из-за чего его трудно понять, покрыть тестами и безопасно изменить.",
        "Сложность = 1 + число точек ветвления: `if`, циклы, `case`, `catch`, тернарный оператор, `&&` и `||`, в TypeScript ещё `??`. Лямбды и вложенные функции считаются частью внешнего метода."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "BigDecimal discount(Order order, Customer c) {\n    if (order == null || c == null) {\n        return BigDecimal.ZERO;\n    }\n    BigDecimal d = BigDecimal.ZERO;\n    if (c.isVip() && order.total() > 10_000) {\n        d = d.add(VIP);\n    } else if (c.isNew()) {\n        d = d.add(WELCOME);\n    }\n    for (Item item : order.items()) {\n        if (item.onSale() && !item.isGift()) {\n            d = d.add(item.saleDiscount());\n        }\n    }\n    try {\n        d = d.add(promo.apply(order));\n    } catch (PromoException e) {\n        log.warn(\"promo skipped\", e);\n    }\n    return d.compareTo(MAX) > 0 ? MAX : d;\n}",
          "good": "int sumPositive(List<Integer> xs, boolean strict) {\n    int sum = 0;\n    for (int x : xs) {\n        if (x > 0 && strict) {\n            sum += x;\n        }\n    }\n    return sum;\n}",
          "note": "11 против 4: при сложности больше 10 правило даёт LOW, простой метод замечаний не получает."
        },
        {
          "platform": "TypeScript",
          "bad": "function canPublish(post: Post, user: User): boolean {\nif (user) {\nif (!user.isBlocked) {\nif (post) {\nif (post.status === \"READY\") {\nif (post.authorId === user.id || user.role === \"ADMIN\") {\n// ... ещё 6 вложенных условий (итого сложность 13)\n}\n}\n}\n}\n}\nreturn false;\n}",
          "good": "function canPublish(post: Post, user: User): boolean {\nif (!user || user.isBlocked) return false;\nif (!post || post.status !== \"READY\") return false;\nreturn post.authorId === user.id || user.role === \"ADMIN\";\n}",
          "note": "13 против 6: ранние возвраты убирают вложенность."
        },
        {
          "platform": "React (TSX)",
          "bad": "export function OrderCard({ order, user, onPay }: Props) {\n  if (!order || order.deleted) return null;\n  const canPay = order.status === \"NEW\" && user?.id === order.ownerId;\n  const price = order.discount ? order.price * 0.9 : order.price;\n  return (\n    <div className={order.urgent ? \"card card-urgent\" : \"card\"}>\n      <h3>{order.title || \"Без названия\"}</h3>\n      {order.items.length > 0 && <Items items={order.items} />}\n      {order.comment && <p>{order.comment}</p>}\n      {order.delivery ? <Delivery d={order.delivery} /> : <Pickup />}\n      {user && user.isAdmin && <AdminTools id={order.id} />}\n      {canPay && price > 0 && <button onClick={() => onPay(order.id)}>Оплатить</button>}\n      {order.tags?.length ? <Tags tags={order.tags} /> : null}\n      <footer>{order.updatedAt ?? order.createdAt}</footer>\n    </div>\n  );\n}",
          "good": "export function OrderCard({ order, user, onPay }: Props) {\n  if (!order) return null;\n  const canPay = order.status === \"NEW\" && user?.id === order.ownerId;\n  const price = order.discount ? order.price * 0.9 : order.price;\n  return (\n    <div className={order.urgent ? \"card card-urgent\" : \"card\"}>\n      <h3>{order.title || \"Без названия\"}</h3>\n      {order.items.length > 0 && <Items items={order.items} />}\n      {order.comment && <p>{order.comment}</p>}\n      {order.delivery ? <Delivery d={order.delivery} /> : <Pickup />}\n      {user && user.isAdmin && <AdminTools id={order.id} />}\n      {canPay && price > 0 && <button onClick={() => onPay(order.id)}>Оплатить</button>}\n      {order.tags?.length ? <Tags tags={order.tags} /> : null}\n      <footer>{order.updatedAt ?? order.createdAt}</footer>\n    </div>\n  );\n}",
          "note": "16 против 15: для компонентов React порог начинается с 16, поэтому первый вариант даёт LOW, второй — без замечания."
        }
      ],
      "why": [
        "Сложный метод может быть полностью корректным, но каждая ветка требует отдельного теста, а любая правка рискует сломать соседний путь. Сложность измерима числом, поэтому в отличие от субъективного «код выглядит плохо» это объективный критерий."
      ],
      "conditions": [
        "Сложность = 1 + число ветвлений. Считаются `if` (включая `else if`), `for`, for-each, `for...of`, `for...in`, `while`, `do...while`, `case` (кроме `default`), `catch`, тернарный `?:`, `&&` и `||` (каждый оператор цепочки), в TypeScript ещё `??` и `??=`.",
        "Лямбды, стрелочные функции и вложенные функции внутри единицы отдельно не проверяются: их ветвления прибавляются к внешнему методу, функции или компоненту.",
        "Обычный метод или функция: сложность 11–15 — LOW, от 16 — MEDIUM. Для функциональных компонентов React пороги на 5 выше: LOW 16–20, MEDIUM от 21.",
        "Метод из одного `switch`, где каждая ветка возвращает константу (таблица соответствий), при превышении порога получает INFO, ниже порога замечания нет.",
        "Пороги задаются конфигурацией сервера (`mnt-001.low-threshold`, `mnt-001.medium-threshold`, `mnt-001.react-component-bonus`) и в интерфейсе MVP не настраиваются.",
        "Подавление: комментарий `reviewer-ignore: MNT-001 причина` на строке объявления или выше, в том числе над аннотациями и JSDoc."
      ],
      "key_formats": null,
      "except": [
        "Сгенерированный код: в первых 20 строках файла есть `@generated`, `Generated by`, `DO NOT EDIT`, `auto-generated` или `<auto-generated>`; путь содержит `generated` или `generated-sources`; файл заканчивается на `.generated.ts`; Java-класс или метод с аннотацией `@Generated`.",
        "Таблица соответствий: метод из одного `switch`, который возвращает литералы, константы или элементы перечисления, получает INFO вместо LOW/MEDIUM.",
        "Не считаются `else`, `default`, `try`, `finally`, `return`, `break`, `continue`, `throw`, вызовы `filter`/`map`, побитовые `&` и `|`, опциональная цепочка `?.`, необязательные параметры и типы, условные типы TypeScript.",
        "Тестовые файлы не исключаются: сложный тест тоже трудно сопровождать."
      ],
      "llm_role": "Сейчас анализатор рассчитывает цикломатическую сложность и даёт статическую рекомендацию по рефакторингу. Индивидуальная рекомендация от LLM для конкретного кода запланирована после MVP.",
      "overlap": "",
      "recommendation": "Используйте ранние возвраты вместо вложенных `if`, вынесите самостоятельные блоки в отдельные методы, замените цепочки `if` и `switch` на таблицу соответствий (`Map`, объект-словарь) или полиморфизм. Для компонента React вынесите части разметки в дочерние компоненты, а вычисления — в хук или функцию вне компонента. Для INFO: если это намеренная таблица соответствий, её можно заменить на `Map` или `EnumMap` либо подавить замечание комментарием."
    }
  },
  {
    "id": "A11Y-001",
    "title": "Изображение без текстовой альтернативы",
    "category": "Accessibility",
    "check_type": "static",
    "platforms": [
      "react"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "docs": {
      "what": [
        "У изображения нет текстовой альтернативы."
      ],
      "examples": [
        {
          "platform": "React (TSX)",
          "bad": "<img src={avatar} />",
          "good": "<img src={avatar} alt={`Аватар ${user.name}`} />",
          "note": "Альтернативный текст связывает изображение с именем пользователя."
        }
      ],
      "why": [
        "Экранный диктор может прочитать имя файла или пропустить изображение, и пользователь упустит его смысл.",
        "Критерии WCAG 2.2: 1.1.1."
      ],
      "conditions": [
        "Проверяются `img`, `area` и `input` с `type=\"image\"`, у которых отсутствует `alt`."
      ],
      "except": [
        "Проверка пропускает `alt=\"\"`, `alt` с заданным выражением, доступное имя через `aria-label` или `aria-labelledby`, роли `presentation` и `none`, скрытые элементы (`aria-hidden=\"true\"`) и теги со spread-атрибутами."
      ],
      "limitations": ACCESSIBILITY_LIMITATIONS,
      "recommendation": "Опишите в `alt` информацию, которую передаёт изображение. Для декоративного изображения используйте `alt=\"\"`."
    }
  },
  {
    "id": "A11Y-002",
    "title": "Обработчик клика на неинтерактивном элементе",
    "category": "Accessibility",
    "check_type": "static",
    "platforms": [
      "react"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "docs": {
      "what": [
        "Неинтерактивный элемент обрабатывает клик без роли или поддержки клавиатуры."
      ],
      "examples": [
        {
          "platform": "React (TSX)",
          "bad": "<div className=\"card\" onClick={open}>Открыть</div>",
          "good": "<button type=\"button\" className=\"card\" onClick={open}>Открыть</button>",
          "note": "Нативная кнопка уже поддерживает фокус и активацию с клавиатуры."
        }
      ],
      "why": [
        "Пользователь клавиатуры может пропустить действие. Без интерактивной роли экранный диктор не объявит элемент как интерактивный.",
        "Критерии WCAG 2.2: 2.1.1, 4.1.2."
      ],
      "conditions": [
        "Проверяются теги `div`, `span`, `li`, `p`, `section`, `article`, `header`, `footer`, `main`, `td`, `tr`, `img`, `label` и `ul` с атрибутом `onClick`.",
        "Замечание появляется, если у элемента нет интерактивной роли или нет ни одного обработчика клавиатуры (`onKeyDown`, `onKeyUp`, `onKeyPress`)."
      ],
      "except": [
        "Нативные интерактивные элементы проходят проверку. Для неинтерактивных тегов допустимо сочетание интерактивной роли с обработчиком клавиатуры или `aria-hidden=\"true\"` вместе с ролью `presentation` либо `none`."
      ],
      "limitations": ACCESSIBILITY_LIMITATIONS,
      "recommendation": "Используйте `<button>` для действий и `<a href>` для переходов. Если заменить элемент нельзя, задайте `role=\"button\"`, `tabIndex={0}` и обработайте Enter и пробел в `onKeyDown`."
    }
  },
  {
    "id": "A11Y-003",
    "title": "Поле формы без подписи",
    "category": "Accessibility",
    "check_type": "static",
    "platforms": [
      "react"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "docs": {
      "what": [
        "У поля формы нет доступной подписи."
      ],
      "examples": [
        {
          "platform": "React (TSX)",
          "bad": "<input type=\"email\" placeholder=\"Email\" />",
          "good": "<>\n  <label htmlFor=\"email\">Email</label>\n  <input id=\"email\" type=\"email\" />\n</>",
          "note": "Подпись остаётся видимой после начала ввода."
        }
      ],
      "why": [
        "Подпись сообщает, что вводить в поле. Связанный `<label>` также увеличивает область нажатия.",
        "Критерии WCAG 2.2: 1.3.1, 3.3.2, 4.1.2."
      ],
      "conditions": [
        "Проверяются `input`, `select` и `textarea` без доступной подписи. `placeholder` не заменяет подпись."
      ],
      "except": [
        "Учитываются `label` вокруг поля, связь `htmlFor` с `id` в том же файле, `aria-label`, `aria-labelledby` и `title`. Проверка пропускает скрытые поля, типы `submit`, `button`, `reset` и `image` у `input`, `aria-hidden=\"true\"` и spread-атрибуты. Если `id` задан выражением и в файле есть `htmlFor` с выражением, анализатор допускает связь."
      ],
      "limitations": ACCESSIBILITY_LIMITATIONS,
      "recommendation": "Свяжите поле с видимым `<label htmlFor>` или поместите его внутрь `<label>`. Если видимая подпись недоступна, задайте `aria-label`."
    }
  },
  {
    "id": "A11Y-004",
    "title": "Кнопка или ссылка без доступного имени",
    "category": "Accessibility",
    "check_type": "static",
    "platforms": [
      "react"
    ],
    "default_severity": "MEDIUM",
    "stage": 1,
    "docs": {
      "what": [
        "Кнопка или ссылка с адресом пуста либо содержит только значок без текстовой подписи."
      ],
      "examples": [
        {
          "platform": "React (TSX)",
          "bad": "<button type=\"button\" onClick={close}><CloseIcon /></button>",
          "good": "<button type=\"button\" onClick={close} aria-label=\"Закрыть\"><CloseIcon /></button>",
          "note": "Доступное имя поясняет назначение значка."
        }
      ],
      "why": [
        "Экранный диктор объявит тип элемента, и пользователь не узнает, какое действие выполнит кнопка или куда ведёт ссылка.",
        "Критерии WCAG 2.2: 4.1.2, 2.4.4."
      ],
      "conditions": [
        "У `button` или `a` с `href` отсутствуют `aria-label`, `aria-labelledby`, `title` и текстовое содержимое."
      ],
      "except": [
        "Учитываются непустой текст на любом уровне вложенности, выражения JSX (кроме комментариев), непустой `alt` вложенного изображения и атрибуты имени. Проверка пропускает `aria-hidden=\"true\"` и теги со spread-атрибутами."
      ],
      "limitations": ACCESSIBILITY_LIMITATIONS,
      "recommendation": "Добавьте видимый текст, `aria-label` с названием действия или визуально скрытый текст для экранного диктора."
    }
  },
  {
    "id": "A11Y-005",
    "title": "Ссылка без адреса используется как кнопка",
    "category": "Accessibility",
    "check_type": "static",
    "platforms": [
      "react"
    ],
    "default_severity": "LOW",
    "stage": 1,
    "docs": {
      "what": [
        "Ссылка без реального адреса выполняет действие по клику."
      ],
      "examples": [
        {
          "platform": "React (TSX)",
          "bad": "<a href=\"#\" onClick={logout}>Выйти</a>",
          "good": "<button type=\"button\" onClick={logout}>Выйти</button>",
          "note": "Выход из аккаунта оформлен как действие."
        }
      ],
      "why": [
        "Ссылка без `href` может выпадать из порядка фокуса, а `href=\"#\"` может прокручивать страницу к началу.",
        "Критерии WCAG 2.2: 2.1.1."
      ],
      "conditions": [
        "У `a` задан `onClick`, а `href` отсутствует, пуст, равен `#` или начинается с `javascript:`."
      ],
      "except": [
        "Проверка пропускает ссылки с реальным адресом или вычисляемым `href`, а также элементы с `role=\"button\"`, заданным `tabIndex` и обработчиком клавиатуры одновременно."
      ],
      "limitations": ACCESSIBILITY_LIMITATIONS,
      "recommendation": "Используйте `<button type=\"button\">` для действия и `<a href>` с реальным адресом для перехода."
    }
  },
  {
    "id": "A11Y-006",
    "title": "Положительный tabIndex",
    "category": "Accessibility",
    "check_type": "static",
    "platforms": [
      "react"
    ],
    "default_severity": "LOW",
    "stage": 1,
    "docs": {
      "what": [
        "Положительный `tabIndex` меняет естественный порядок фокуса."
      ],
      "examples": [
        {
          "platform": "React (TSX)",
          "bad": "<input aria-label=\"Логин\" tabIndex={1} />",
          "good": "<input aria-label=\"Логин\" />",
          "note": "Поле уже получает фокус в естественном порядке."
        }
      ],
      "why": [
        "Переходы по Tab могут идти в порядке, отличном от порядка элементов на странице.",
        "Критерии WCAG 2.2: 2.4.3."
      ],
      "conditions": [
        "Явное числовое значение `tabIndex` или `tabindex` больше нуля, например `tabIndex={1}` или `tabIndex=\"2\"`."
      ],
      "except": [
        "Ноль, отрицательные значения и вычисляемые выражения вроде `tabIndex={index + 1}` не вызывают замечание."
      ],
      "limitations": ACCESSIBILITY_LIMITATIONS,
      "recommendation": "Расположите элементы в DOM в порядке, удобном для навигации. Для нативных полей и кнопок сохраните естественный фокус, а при необходимости включить другой элемент в последовательность Tab используйте `tabIndex={0}`."
    }
  }
];
