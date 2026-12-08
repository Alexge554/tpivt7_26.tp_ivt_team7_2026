# Методы анализа производительности

[README](../README.md) · [Анализ безопасности](security-analysis.md) · [Анализ надёжности](reliability-analysis.md)

`PerformanceAnalyzer` проверяет уже полученный исходный текст: БД, GitHub и LLM не нужны, код не исполняется. Требования, исключения и примеры: вики, страница «Требования к правилам производительности PERF» (#46).

```java
List<SecurityFinding> findings = new PerformanceAnalyzer(
    "src/OrderService.java", source, Platform.java, Set.of("PERF-001", "PERF-006")).analyze();
```

Неизвестный ID даёт `IllegalArgumentException`. Правило, которое не относится к платформе файла, пропускается без ошибки. Пропускаются node_modules, dist, build, target, .git, `*.min.js`, `*.d.ts` и тестовые файлы (`test`, `tests`, `__tests__`, `fixtures`, `*Test.java`, `*.spec.ts(x)`, `*.test.ts(x)`). Формат замечаний тот же, что у правил надёжности, `category: "Performance"`. Комментарий `reviewer-ignore: PERF-00X причина` на строке замечания или строкой выше помечает его как `suppressed`.

## Циклы

Пять правил ищут вызов в теле цикла. Циклом считаются `for`, for-each, `for...of`, `for...in`, `while`, `do ... while`; в Java `forEach` и операции потока (`map`, `filter`, `flatMap`, `forEach`, `anyMatch`, `allMatch`, `noneMatch`, `peek`) после `.stream()`, `Stream.of`, `IntStream.range`; в TypeScript методы массива `forEach`, `map`, `filter`, `flatMap`, `some`, `every`, `reduce`, `find`, `findIndex` с колбэком. `Optional.map` и `pipe(map(...))` циклом не считаются. Малый цикл — `for (i = 0; i < N; ...)` с литералом N или обход литерала из N элементов: N ≤ 3 для PERF-001, N ≤ 10 для PERF-004, PERF-005, PERF-006.

## Реализованные проверки

| Правило | Платформы | Что срабатывает | Что не срабатывает |
|---|---|---|---|
| PERF-001 | Java, TS-бэкенд | В цикле `find*`, `exists*`, `count*`, `getById` у репозитория Spring Data (тип или имя на `Repository`/`Repo`), запросы `EntityManager`, `JdbcTemplate`, `Statement`; `query` у `pool`, `client`, `db`, `conn` или переменной из `new Pool/Client`, `pool.connect()`. MEDIUM, если аргумент зависит от итерации, иначе LOW | Малый цикл; `while`/`do` с переменной пагинации (`page`, `offset`, `cursor`, `after`, `pageable`, `lastId`) в аргументах; пакетные запросы вне цикла |
| PERF-002 | Java, TS-бэкенд | Java: `.block()`, `.blockFirst()`, `.blockLast()`, `.join()`, `get()` у `Future`, `Thread.sleep` в методе, возвращающем `Mono`/`Flux`, и в колбэках `thenApply` и др.; TS: `fs.*Sync`, `execSync`, `spawnSync`, `execFileSync`, `pbkdf2Sync`, `scryptSync`, `zlib.*Sync`, `bcrypt.hashSync/compareSync` в async-функции или обработчике `app`/`router` | Код верхнего уровня; скрипты (`#!`, каталоги `scripts`, `bin`, `tools`, `*.config.ts`); `Mono.fromCallable/fromRunnable` с `boundedElastic` в цепочке |
| PERF-003 | Angular | `.subscribe` внутри колбэка другого `.subscribe` (стрелка, `function`, объект наблюдателя). MEDIUM, если во внутреннем вызове есть параметр или переменная внешнего колбэка, иначе LOW | Внутренняя подписка в `setTimeout`, `setInterval`, `addEventListener`, `requestAnimationFrame`; `switchMap` и др. в `pipe` |
| PERF-004 | все | В цикле `contains`, `indexOf`, `lastIndexOf`, `remove(объект)`, `Collections.frequency` (Java) или `includes`, `indexOf`, `find`, `findIndex`, `some` (TS) у списка или массива, объявленного в файле вне цикла. Тип берётся из ближайшего объявления имени перед вызовом | Тип не виден в файле; `Set`, `Map`; литерал до 10 элементов; коллекция, которую обходит сам цикл; `remove(int)` |
| PERF-005 | все | В цикле `Pattern.compile`, `matches`, `replaceAll`, `replaceFirst`, `split` с литералом длиннее символа, `DateTimeFormatter.ofPattern`, `new SimpleDateFormat/DecimalFormat/ObjectMapper/Gson`, `MessageDigest/Cipher.getInstance`; TS `new RegExp`, `JSON.parse/stringify`, `structuredClone`, `sort`/`toSorted`, `new Intl.*`, если аргумент не меняется между итерациями | Аргумент — переменная цикла, объявлен в теле или меняется в цикле (присваивание, `++`, `push`, `splice` и др.); малый цикл; `Matcher.matches()` |
| PERF-006 | Java | `s += ...` или `s = s + ...` для `String`, объявленной вне цикла; одно замечание на переменную и внешний цикл, `line_end` — последняя конкатенация | Переменная объявлена в цикле; малый цикл; `StringBuilder` |

Ограничения MVP: запросы и подписки в методах, вызванных из цикла или колбэка, не находятся; список дорогих операций PERF-005 задан в коде.
