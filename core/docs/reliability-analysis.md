# Методы анализа надёжности

[README](../README.md) · [Анализ безопасности](security-analysis.md)

`ReliabilityAnalysisService` анализирует уже полученный исходный текст. БД, GitHub и LLM ему не нужны, код не исполняется. Состояние создаётся заново для каждого вызова, поэтому сервис можно использовать параллельно.

```java
List<SecurityFinding> findings = reliabilityAnalysisService.analyze(
    "src/OrderService.java", source, Platform.java);

// Только выбранные правила:
List<SecurityFinding> selected = reliabilityAnalysisService.analyze(
    "src/order.ts", source, Platform.ts_backend, Set.of("REL-001", "REL-005"));
```

Пустой набор правил отключает проверки. Неизвестный или нереализованный ID (в том числе LLM-правило REL-002) даёт `IllegalArgumentException`. Правило, которое не относится к платформе файла, пропускается без ошибки. Путь обязателен, исходный текст и платформа не могут быть `null`. Файлы в node_modules, dist, build, target, .git, а также `*.min.js` и `*.d.ts` пропускаются.

Замечания выдаются в том же формате, что у правил безопасности (`SecurityFinding`, раздел 4 спецификации) с `category: "Reliability"`, номерами строк начала и конца и первой строкой фрагмента. Комментарий `reviewer-ignore: REL-00X причина` на строке замечания или строкой выше помечает его как `suppressed`.

## Реализованные проверки

| Правило | Платформы | Что срабатывает | Что не срабатывает |
|---|---|---|---|
| REL-001 | все | Пустой `catch` или `catch` только с комментарием; `catch`, где переменная исключения не используется и нет `throw`, логирования (`log.*`, `logger.*`, `console.error/warn`), ответа `res.status(5xx)` или вызова обработчика ошибки (`next`, `*Error*`, `*fail*`, `reject` и т.п.); TS `.catch(() => {})`, `.catch(function () {})`, `.catch(noop)` | Комментарий `ignore: причина` в блоке; `Thread.currentThread().interrupt()`; `return` значения по умолчанию при узком Java-исключении |
| REL-003 | Java, TS-бэкенд | Java: локальная переменная типа Connection, Statement, ResultSet, потоков, Reader/Writer, Scanner, Socket и т.д., созданная через `new` или фабрику (`getConnection`, `prepareStatement`, `executeQuery`, `openStream` …) вне `try (...)`, в том числе объявленная через `var`; TS: `pool.connect()` без `client.release()` в `finally`, `fs.promises.open()` без `close()` в `finally` | `close()`/`release()` в `finally`; ресурс возвращается, сохраняется в поле или передаётся целиком в другой вызов; ресурс не создаётся в этом месте |
| REL-004 | React, Angular | React: в `useEffect`/`useLayoutEffect` есть `setInterval`, `addEventListener`, `new WebSocket/EventSource`, `.subscribe(`, `.observe(` без парной операции в возвращаемой функции очистки (для таймера с простым присваиванием `clearInterval` должен получить тот же идентификатор); Angular (`@Component`, `@Directive`): `.subscribe(` на `interval`, `timer`, `fromEvent`, `new Subject/BehaviorSubject/ReplaySubject`, `store.select`, `valueChanges`, `router.events`, а также на поле, которому в файле присвоен такой поток (`tick$ = interval(1000)`) | `takeUntil`, `takeUntilDestroyed`, `take(…)`, `first()`; подписка сохранена (или добавлена в `Subscription` через `add`) и отменяется через `unsubscribe()` в `ngOnDestroy`; HTTP-запросы; эффект возвращает переменную (`return unsubscribe`) — очистку проверить нельзя |
| REL-005 | TS-бэкенд, React, Angular | `array.forEach(async …)`; вызов-оператор функции или метода, объявленных `async` в этом же файле, `fetch(…)` и `Promise.all/allSettled/race/any(…)` без `await`, `return`, присваивания, `void` и обработки ошибки; цепочка только из `.then(onFulfilled)` и `.finally(…)` ошибку не обрабатывает | `void fn()`; `await`, `return`, присваивание, `.catch(…)` или `.then(onFulfilled, onRejected)` в цепочке; `router.navigate` в Angular |
| REL-006 | все | Java: `.get()`/`getAsInt()` и аналоги после `find…(…)`, `max`, `min`, `average`, `reduce`, `Optional.ofNullable(…)`, а также на переменной типа `Optional`, если вызов не защищён простой проверкой наличия значения (`if` или ранний `return`/`throw` для пустого `Optional`); TS: оператор `!` сразу после `map.get(key)`, `find`, `findLast`, `querySelector`, `getElementById`, `getItem`, `closest` | `get()` на `AtomicReference`, `ThreadLocal`, `Supplier` и т.п.; `createRoot(document.getElementById("root")!)`; объявление `el!: ElementRef`; `!=`/`!==` |
| REL-007 | Java | `==`/`!=`, где один из операндов — строковый литерал, переменная, параметр или поле, объявленные в файле как `String`, или вызов метода этого файла с возвращаемым типом `String` (`role() == ADMIN`) | Сравнение с `null`, `char`-литералы, числа, enum |

Серьёзность MEDIUM. Для REL-001 серьёзность LOW, если перехватывается узкий Java-тип исключения и в блоке есть комментарий без префикса `ignore:`.

## Ограничения

Анализатор лексический: у него нет синтаксического дерева и информации о типах. Поэтому:

- REL-005 по спецификации требует типов (ts-morph, TypeChecker). Без них распознаются только функции, объявленные `async` в том же файле, `fetch` и `forEach(async …)`. Промисы из импортированных функций не находятся.
- REL-006 для TypeScript проверяет `!` только после вызовов из списка спецификации, а не по типу выражения.
- REL-007 знает тип только по объявлению в этом же файле. Строки из полей других классов и результатов методов распознаются, только если второй операнд — строковый литерал.
- Неочевидную передачу владения ресурсом (REL-003) и нестандартную отписку (REL-004) по спецификации разбирает LLM после MVP. Сейчас передача целиком в другой вызов считается сменой владельца, а при неизвестной функции очистки замечание не выдаётся.

Для точной реализации REL-005 и REL-006 понадобится сервис типов TypeScript (`type-service`).

## Подключение к запуску анализа

`AnalysisWorker` вызывает `ReliabilityAnalysisService` для каждого проверяемого файла PR вместе с `SecurityAnalysisService`. Выполняются только включённые в настройках запуска правила из `ReliabilityAnalyzer.SUPPORTED_RULES`; правило другой платформы пропускается. Замечания обоих анализаторов сортируются по строке, сохраняются в `findings` (одно на правило и строку) и учитываются в сводке анализа (`findings_total`, `by_severity`, `by_category.Reliability`), поэтому видны в отчёте и в `report.json`. Каталог (`available`) и настройки проверки (`execution_available`) показывают эти правила готовыми к запуску; общий список реализованных правил — `ImplementedRules`.
