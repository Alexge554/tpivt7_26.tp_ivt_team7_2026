// Каталог правил безопасности SEC-001–SEC-010 — тексты из спецификации проверок 1.4
// (тот же снимок, что загружает в БД миграция core/.../V3__seed_rule_catalogue.sql).
// Формат повторяет ответ GET /api/v1/rules/{rule_id} (см. «3. API»); docs — поля rules.docs.
// Пока метода нет в core, данные отдаёт Api.getRules() / Api.getRule().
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
          "platform": "Java (JDBC)",
          "bad": "String sql = \"SELECT * FROM users WHERE email = '\" + email + \"'\";\nResultSet rs = statement.executeQuery(sql);",
          "good": "PreparedStatement ps = conn.prepareStatement(\n    \"SELECT * FROM users WHERE email = ?\");\nps.setString(1, email);\nResultSet rs = ps.executeQuery();",
          "note": ""
        },
        {
          "platform": "TypeScript (node-postgres)",
          "bad": "const { rows } = await pool.query(\n  `SELECT * FROM users WHERE email = '${email}'`);",
          "good": "const { rows } = await pool.query(\n  \"SELECT * FROM users WHERE email = $1\", [email]);",
          "note": ""
        }
      ],
      "why": [
        "Подставленное значение становится частью SQL-команды. Ввод `' OR '1'='1` возвращает всех пользователей, а `'; DROP TABLE users; --` может уничтожить данные. Компилятор видит обычную строку и не знает, что в неё попало значение из запроса пользователя."
      ],
      "conditions": [
        "Найден вызов, выполняющий SQL. Java: `Statement.execute*`, `createQuery`, `createNativeQuery`, `JdbcTemplate.query*/update/execute`. TypeScript (драйвер node-postgres): `pool.query`, `client.query`.",
        "Аргумент — строка, собранная через `+`, `String.format`, `.formatted()`, `StringBuilder.append`, шаблонный литерал с `${}`, либо переменная, которой такая строка присвоена в этом же методе.",
        "В строке есть хотя бы одна нелитеральная часть: переменная, параметр или вызов метода.",
        "Серьёзность повышается до CRITICAL, если нелитеральная часть прослеживается до данных запроса (`@RequestParam`, `@PathVariable`, `@RequestBody`, `req.query`, `req.body`, `req.params`). На этапе 1 отслеживание идёт в пределах одного метода, с этапа 2 между методами."
      ],
      "key_formats": null,
      "except": [
        "Все части строки — константы (`static final`, литералы).",
        "Динамическая часть — имя таблицы или столбца из белого списка (enum, фиксированный набор). Это решает LLM."
      ],
      "llm_role": "Получает метод целиком. Определяет, откуда берётся подставляемое значение (ввод пользователя, константа, белый список) и действительно ли оно попадает в SQL. Возвращает вердикт и уверенность.",
      "overlap": "",
      "recommendation": "Использовать параметризованные запросы: `PreparedStatement` с плейсхолдером `?` в Java, плейсхолдеры `$1`, `$2` с массивом значений в node-postgres."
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
          "bad": "new ProcessBuilder(\"sh\", \"-c\", \"ping -c 1 \" + host).start();",
          "good": "if (!host.matches(\"[a-zA-Z0-9][a-zA-Z0-9.-]*\")) {\n    throw new IllegalArgumentException(\"Bad host\");\n}\nnew ProcessBuilder(\"ping\", \"-c\", \"1\", host).start();",
          "note": ""
        },
        {
          "platform": "TypeScript (Node.js)",
          "bad": "import { exec } from \"node:child_process\";\nexec(`ping -c 1 ${host}`, callback);",
          "good": "import { execFile } from \"node:child_process\";\nif (!/^[a-zA-Z0-9][a-zA-Z0-9.-]*$/.test(host)) throw new Error(\"Bad host\");\nexecFile(\"ping\", [\"-c\", \"1\", host], callback);",
          "note": ""
        }
      ],
      "why": [
        "Если команда запускается через shell (`sh -c` в Java, `exec` в Node.js), ввод `example.com; rm -rf /` превращает вызов ping в выполнение произвольных команд на сервере. Даже без shell (`Runtime.exec(String)`) внешнее значение может подменить аргументы команды, например передать ключ `-f`. Компилятор видит обычные строки."
      ],
      "conditions": [
        "Java: `ProcessBuilder` или `Runtime.exec`, где запуск идёт через `\"sh\", \"-c\"` или `\"cmd\", \"/c\"` со строкой, собранной конкатенацией (HIGH). Вызов `Runtime.exec(String)` с подстановкой внешнего значения без shell даёт подмену аргументов (MEDIUM).",
        "TypeScript: `exec`, `execSync` из `child_process`; `spawn` и `execFile` с опцией `shell: true`.",
        "В команде есть нелитеральная часть.",
        "LLM определяет, приходит ли значение извне. Внешний источник: CRITICAL, иначе HIGH."
      ],
      "key_formats": null,
      "except": [
        "Команда целиком константа.",
        "`execFile` или `ProcessBuilder` с раздельными аргументами и значением, прошедшим проверку по белому списку."
      ],
      "llm_role": "Оценивает происхождение значения и достаточность проверки перед вызовом (белый список, регулярное выражение).",
      "overlap": "",
      "recommendation": "Не запускать shell. Передавать аргументы массивом (`ProcessBuilder`, `execFile`), проверять ввод по белому списку. По возможности заменить вызов команды библиотекой."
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
          "bad": "Path file = Path.of(\"/var/uploads/\" + fileName);\nreturn Files.readAllBytes(file);",
          "good": "Path base = Path.of(\"/var/uploads\").toRealPath();\nPath file = base.resolve(fileName).normalize();\nif (!file.startsWith(base)) {\n    throw new SecurityException(\"Bad path\");\n}\nreturn Files.readAllBytes(file);",
          "note": ""
        },
        {
          "platform": "TypeScript (Express)",
          "bad": "const file = path.join(\"/var/uploads\", String(req.query.name));\nconst data = await fs.readFile(file);",
          "good": "const base = path.resolve(\"/var/uploads\");\nconst file = path.resolve(base, String(req.query.name));\nif (!file.startsWith(base + path.sep)) return res.sendStatus(400);\nconst data = await fs.readFile(file);",
          "note": ""
        }
      ],
      "why": [
        "Имя файла `../../etc/passwd` уводит чтение за пределы каталога загрузок и раскрывает любые файлы, доступные процессу. Код с конкатенацией пути отлично компилируется и работает на обычных именах."
      ],
      "conditions": [
        "Найден вызов файлового API. Java: `new File`, `Paths.get`, `Path.of`, `Files.*`, `FileInputStream`. TypeScript: `fs.readFile*`, `fs.writeFile*`, `fs.createReadStream`, `res.sendFile`.",
        "В построении пути участвует нелитеральная часть.",
        "Перед использованием нет нормализации с проверкой, что итоговый путь начинается с базового каталога.",
        "LLM определяет источник значения. Из HTTP-запроса или другого внешнего источника: HIGH."
      ],
      "key_formats": null,
      "except": [
        "Путь целиком константный.",
        "Значение генерирует сервер (UUID, идентификатор из БД) и оно не приходит от клиента.",
        "Имя очищено функцией `path.basename` или `FilenameUtils.getName`."
      ],
      "llm_role": "Оценивает происхождение значения и корректность проверки (нормализация и префикс).",
      "overlap": "",
      "recommendation": "Нормализовать путь и проверять, что он находится внутри базового каталога. Хранить файлы под серверными идентификаторами, а не под именами из запроса."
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
    "severity_note": "Серьёзность по умолчанию HIGH.",
    "docs": {
      "what": [
        "Объекты читаются из недоверенного источника встроенной сериализацией Java (`ObjectInputStream`) либо включена небезопасная полиморфная десериализация в Jackson."
      ],
      "examples": [
        {
          "platform": "Java",
          "bad": "ObjectInputStream in = new ObjectInputStream(request.getInputStream());\nObject obj = in.readObject();",
          "good": "ObjectMapper mapper = new ObjectMapper();\nUserDto dto = mapper.readValue(request.getInputStream(), UserDto.class);",
          "note": ""
        }
      ],
      "why": [
        "Специально подготовленный поток байт при десериализации может запустить цепочку вызовов и выполнить произвольный код на сервере. Это одна из самых известных категорий уязвимостей Java."
      ],
      "conditions": [
        "Вызов `readObject()` у `ObjectInputStream`, если поток создан из HTTP-запроса, сокета, очереди сообщений или загруженного файла. Признак ищется по имени и происхождению переменной; остальные случаи получают серьёзность MEDIUM.",
        "Вызов `ObjectMapper.enableDefaultTyping()` или `activateDefaultTyping(...)` с не ограниченным белым списком типов.",
        "Использование `XMLDecoder` и `XStream.fromXML` без белого списка типов."
      ],
      "key_formats": null,
      "except": [
        "Установлен `ObjectInputFilter` (`setObjectInputFilter`) с белым списком.",
        "Тестовые каталоги."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "",
      "recommendation": "Заменить встроенную сериализацию на JSON или Protobuf с явным целевым типом. Если сериализация необходима, ограничить допустимые классы через `ObjectInputFilter`."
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
    "severity_note": "Серьёзность по умолчанию HIGH; LOW для * и без credentials.",
    "docs": {
      "what": [
        "Сервер разрешает запросы с любого origin одновременно с передачей cookie и заголовков авторизации."
      ],
      "examples": [
        {
          "platform": "Java (Spring)",
          "bad": "registry.addMapping(\"/**\")\n    .allowedOriginPatterns(\"*\")\n    .allowCredentials(true);",
          "good": "registry.addMapping(\"/**\")\n    .allowedOrigins(\"https://app.example.com\")\n    .allowCredentials(true);",
          "note": ""
        },
        {
          "platform": "TypeScript (Express)",
          "bad": "app.use(cors({ origin: true, credentials: true }));",
          "good": "app.use(cors({\n  origin: [\"https://app.example.com\"],\n  credentials: true,\n}));",
          "note": ""
        }
      ],
      "why": [
        "Если сервер «отражает» любой Origin и разрешает `credentials`, браузер считает ответ разрешённым для любого сайта. Тогда вредоносный сайт может от имени вошедшего пользователя обращаться к вашему API и читать ответы. Такая настройка компилируется и работает у всех."
      ],
      "conditions": [
        "Настройка CORS «отражает» любой origin, то есть возвращает в ответе тот Origin, с которого пришёл запрос: `origin: true`, `allowedOriginPatterns(\"*\")`, функция, всегда возвращающая true или сам origin, ручная установка заголовка Access-Control-Allow-Origin значением заголовка Origin из запроса.",
        "В той же настройке включены `credentials`: `credentials: true`, `allowCredentials(true)`. Совпадение пунктов 1 и 2: HIGH.",
        "Буквальная звёздочка вместе с `credentials` (`origin: \"*\"` + `credentials: true`, `allowedOrigins(\"*\")` + `allowCredentials(true)`): LOW. Это не уязвимость, а ошибка конфигурации: браузер откажется передавать cookie при `*`, а Spring отклоняет такую настройку исключением `IllegalArgumentException`. Скорее всего, запросы с авторизацией просто не работают.",
        "Произвольный origin без `credentials`: LOW с рекомендацией проверить, что API не отдаёт приватные данные."
      ],
      "key_formats": null,
      "except": [
        "Явный список конкретных origin."
      ],
      "llm_role": "Только объяснение и патч.",
      "overlap": "",
      "recommendation": "Указать явный белый список origin. Не включать `credentials` без необходимости."
    }
  }
];
