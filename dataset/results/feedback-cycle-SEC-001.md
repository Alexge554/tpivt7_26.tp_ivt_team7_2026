# Цикл улучшения правила по обратной связи: SEC-001

Задача #123, регламент: вики «Регламент разбора обратной связи». Прогон 12.12.2026, режим static (правило статическое,
LLM его не подтверждает), совпадение: правило и строка ±1.

## Разбор

Случаи, которые пользователь отметил бы как «Ложное срабатывание»: в строковом литерале не секрет, а ссылка на него.

| Конструкция | Пример | Решение |
|---|---|---|
| Имя параметра или атрибута | `PASSWORD_PARAM = "password"`, `TOKEN_CLAIM = "access_token"` | Ошибка правила |
| Ключ настройки | `SECRET_KEY_PROPERTY = "app.jwt.secret"` | Ошибка правила |
| Плейсхолдер | `password = "${DB_PASSWORD}"`, `"{{ API_TOKEN }}"` | Ошибка правила: спецификация приводит `@Value("${jwt.secret}")` как правильный вариант |
| Ключ хранилища | `TOKEN_STORAGE_KEY = "refresh_token"` | Ошибка правила |

## Правка

`SecurityAnalyzer`: имена с окончаниями `param`, `parameter`, `property`, `prop`, `attribute`, `attr`, `claim`, `column`,
`storage_key` не считаются именами секретов; значения вида `a.b.c` (сегменты из букв, не больше одной цифры в конце),
`${...}` и `{{...}}` не считаются секретами. Значение `"password"` у переменной `password`, `"Pa55.word"`,
`"a1b2.c3d4e5f6"` по-прежнему дают замечание.

Примеры: `SecurityAnalysisServiceTests.secretReferencesAreNotSecrets`, `hardcodedValuesNextToReferencesAreStillSecrets`;
датасет `SEC-001/*/neg_fb_*`, `pos_fb_*` (поле `"source": "feedback"`).

## До и после

| | TP | FP | FN | Precision | Recall | F1 |
|---|---|---|---|---|---|---|
| До правки | 2 | 7 | 0 | 0.22 | 1.00 | 0.36 |
| После правки | 2 | 0 | 0 | 1.00 | 1.00 | 1.00 |

Повторить: из каталога `core`

```
mvnw -q compile exec:java -Dexec.mainClass=ru.ssau.autoreview.eval.Evaluation "-Dexec.args=../dataset --modes static --rules SEC-001 --out ../dataset/results/sec-001"
```

Первый прогон до правки пишет `metrics.csv`, второй после правки показывает ΔPrecision и ΔF1 в `report.md`.
