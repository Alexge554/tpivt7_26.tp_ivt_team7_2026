// Моковые данные анализа и отчёта в формате «3. API»: POST /analyses, GET /analyses/{id},
// POST /analyses/{id}/cancel, GET /analyses/{id}/findings, GET /findings/{id}, GET /analyses/{id}/report.json,
// GET /projects/{id}. Пока этих методов нет в core, их имитирует Api (api.js) поверх этого файла.
// Данные отчёта — как на макете «03 Отчёт». Запуск из веба проходит этапы за ~8 секунд
// (в очереди → получение кода → разбор → правила → отчёт) и завершается отчётом.
//
// Демонстрация состояний без бэкенда (параметр в адресе до #):
//   ?report=empty      — анализ без замечаний («Замечаний не найдено»)
//   ?report=not-found  — анализ не найден или удалён
//   ?report=large      — 120 замечаний: постраничный вывод, длинные пути, отметки, подавленные
//   ?analysis=failed   — запуск завершается ошибкой на этапе «Правила»
// Отметки «Ложное срабатывание» / «Исправлено» и возврат подавлений хранятся в sessionStorage вкладки.
const ReportMock = (() => {
  // Готовый анализ с макета: открывается по ссылке #/analyses/<ANALYSIS_ID> без запуска
  const ANALYSIS_ID = '7b0c3c2e-5a8f-4d1e-9a51-1f2e3d4c5b6a';
  const MIN_CONFIDENCE = 0.6;
  const LLM_RULES = ['SEC-003', 'REL-002'];
  const FILES_TOTAL = 120;

  // Запуски из веба (id → данные запуска) — в sessionStorage, чтобы анализ «продолжался» после перезагрузки
  const LAUNCHES_KEY = 'autoreview.mock.analyses';
  // Ход имитации: секунды от запуска, когда начинается этап
  const TIMELINE = { ingest: 1, parse: 2.5, rules: 4, report: 7.5, completed: 8 };

  const PROJECT = {
    id: 'c1d2e3f4-0000-4000-8000-000000000001',
    name: 'shop-backend',
    repo_full_name: 'acme/shop-backend'
  };

  // Названия правил — спецификация проверок 1.4 (до появления в вебе всех 24 правил из GET /rules)
  const RULE_TITLES = {
    'SEC-001': 'Секреты в коде и токены в браузерном хранилище',
    'SEC-002': 'Конкатенация данных в SQL-запросе',
    'SEC-003': 'Отсутствие авторизации для изменяющей операции',
    'SEC-004': 'XSS через небезопасный вывод HTML',
    'SEC-005': 'Слабый алгоритм хеширования или шифрования',
    'SEC-006': 'Командная инъекция',
    'SEC-007': 'Выход за пределы каталога (path traversal)',
    'SEC-008': 'Небезопасная десериализация (Java)',
    'SEC-009': 'Выполнение строки как кода: eval и new Function',
    'SEC-010': 'Небезопасная настройка CORS',
    'REL-001': 'Пустой catch или потеря исключения',
    'REL-002': 'Отсутствие валидации входных данных',
    'REL-003': 'Неосвобождённые ресурсы',
    'REL-004': 'Подписки и эффекты без очистки',
    'REL-005': 'Забытый await (floating promise)',
    'REL-006': 'Небезопасное разыменование значения, которого может не быть',
    'REL-007': 'Сравнение строк через == (Java)',
    'PERF-001': 'Запрос к базе данных внутри цикла',
    'PERF-002': 'Блокирующий вызов в асинхронном контексте',
    'PERF-003': 'Вложенный subscribe в RxJS',
    'PERF-004': 'Линейный поиск по коллекции внутри цикла',
    'PERF-005': 'Повторное дорогое вычисление внутри цикла',
    'PERF-006': 'Конкатенация строк в цикле',
    'MNT-001': 'Высокая цикломатическая сложность'
  };

  // Замечания — как на макете «03 Отчёт»
  const finding = (fields) => ({
    check_type: 'static',
    confidence: 1.0,
    verified: null,
    suggested_fix: null,
    suppressed: false,
    feedback: null,
    ...fields
  });

  const FINDINGS = [
    finding({
      id: 'f0e1d2c3-1111-4222-8333-444455556666',
      rule_id: 'SEC-002', category: 'Security', severity: 'CRITICAL',
      file: 'src/main/java/app/UserRepository.java', line_start: 42, line_end: 42,
      snippet: 'statement.executeQuery("SELECT * FROM users WHERE id = " + id);',
      message: 'Значение из запроса вставляется в SQL напрямую: возможна SQL-инъекция.',
      recommendation: 'Использовать PreparedStatement с параметром ? вместо конкатенации строки.'
    }),
    finding({
      id: 'a1b2c3d4-2222-4333-8444-555566667777',
      rule_id: 'SEC-001', category: 'Security', severity: 'HIGH',
      file: 'src/main/java/app/config/JwtConfig.java', line_start: 14, line_end: 14,
      snippet: 'private static final String SECRET = "super_secret_jwt_key_12345";',
      message: 'JWT-секрет записан в коде строкой.',
      recommendation: 'Вынести секрет в переменную окружения или менеджер секретов.'
    }),
    finding({
      id: 'b2c3d4e5-3333-4444-8555-666677778888',
      rule_id: 'SEC-004', category: 'Security', severity: 'HIGH',
      file: 'web/src/components/CommentView.tsx', line_start: 27, line_end: 27,
      snippet: '<div dangerouslySetInnerHTML={{ __html: comment.text }} />',
      message: 'Текст комментария выводится как HTML без очистки.',
      recommendation: 'Выводить значение как текст или очищать HTML через DOMPurify.sanitize().'
    }),
    finding({
      id: 'c3d4e5f6-4444-4555-8666-777788889999',
      rule_id: 'PERF-001', category: 'Performance', severity: 'MEDIUM',
      file: 'src/main/java/app/OrderService.java', line_start: 88, line_end: 88,
      snippet: 'Order order = orderRepository.findById(orderId);',
      message: 'Для каждого заказа выполняется отдельный запрос к БД.',
      recommendation: 'Загрузить данные одним запросом до цикла (findAllById, оператор IN).'
    }),
    finding({
      id: 'd4e5f6a7-5555-4666-8777-88889999aaaa',
      rule_id: 'REL-004', category: 'Reliability', severity: 'MEDIUM',
      file: 'web/src/app/orders/orders.component.ts', line_start: 35, line_end: 35,
      snippet: 'interval(1000).subscribe(val => this.updateData(val));',
      message: 'Подписка на interval не отменяется при уничтожении компонента.',
      recommendation: 'Отписываться в ngOnDestroy или использовать takeUntilDestroyed().'
    }),
    finding({
      id: 'e5f6a7b8-6666-4777-8888-9999aaaabbbb',
      rule_id: 'MNT-001', category: 'Maintainability', severity: 'LOW',
      file: 'src/main/java/app/PricingService.java', line_start: 120, line_end: 120,
      snippet: 'if (user.isVip()) { if (order.isBulk()) { ... } }',
      message: 'Сложность метода calculate — 13 при пороге 10.',
      recommendation: 'Разбить метод на несколько вспомогательных функций.'
    })
  ];

  // Фрагменты кода для карточки замечания (поле code в GET /findings/{id})
  const CODE = {
    'f0e1d2c3-1111-4222-8333-444455556666': { start_line: 37, lines: [
      'public User findById(String id) throws SQLException {',
      '    try (Connection conn = dataSource.getConnection();',
      '         Statement statement = conn.createStatement()) {',
      '',
      '        // id приходит из параметра запроса /users/{id}',
      '        statement.executeQuery("SELECT * FROM users WHERE id = " + id);',
      '        if (!rs.next()) {',
      '            throw new NotFoundException("User " + id);',
      '        }',
      '        return mapUser(rs);',
      '    }'
    ] },
    'a1b2c3d4-2222-4333-8444-555566667777': { start_line: 9, lines: [
      'import org.springframework.context.annotation.Configuration;',
      '',
      '@Configuration',
      'public class JwtConfig {',
      '    // Хранение секрета в открытом виде небезопасно',
      '    private static final String SECRET = "super_secret_jwt_key_12345";',
      '',
      '    public String getSecret() {',
      '        return SECRET;',
      '    }',
      '}'
    ] },
    'b2c3d4e5-3333-4444-8555-666677778888': { start_line: 22, lines: [
      'type Props = { comment: Comment };',
      '',
      'export const CommentView = ({ comment }: Props) => {',
      '  return (',
      '    <div className="comment-box">',
      '      <div dangerouslySetInnerHTML={{ __html: comment.text }} />',
      '    </div>',
      '  );',
      '};'
    ] },
    'c3d4e5f6-4444-4555-8666-777788889999': { start_line: 83, lines: [
      'public void processOrders(List<Long> orderIds) {',
      '    log.info("Processing {} orders", orderIds.size());',
      '    for (Long orderId : orderIds) {',
      '        // N+1 вызовов базы данных',
      '        Order order = orderRepository.findById(orderId);',
      '        processOrder(order);',
      '    }',
      '}'
    ] },
    'd4e5f6a7-5555-4666-8777-88889999aaaa': { start_line: 30, lines: [
      '  constructor(private readonly orders: OrdersService) {}',
      '',
      '  ngOnInit() {',
      '    // Подписка остаётся активной после уничтожения компонента',
      '    interval(1000).subscribe(val => this.updateData(val));',
      '  }',
      '}'
    ] },
    'e5f6a7b8-6666-4777-8888-9999aaaabbbb': { start_line: 115, lines: [
      '    /**',
      '     * Итоговая цена заказа с учётом скидок.',
      '     */',
      '    public double calculate(Order order, User user) {',
      '        // Слишком много вложенных условий if/else',
      '        if (user.isVip()) { if (order.isBulk()) { ... } }',
      '        return finalPrice;',
      '    }'
    ] }
  };

  const FILES_SKIPPED = [
    { file: 'web/src/big.generated.ts', reason: 'file_too_large' },
    { file: 'core/Broken.java', reason: 'parse_error' }
  ];

  // ?report=large: 120 замечаний на основе шаблонов выше
  function largeFindings() {
    const longDir = 'src/main/java/ru/ssau/autoreview/infrastructure/persistence/repositories/legacy/compat/';
    return Array.from({ length: 120 }, (_, i) => {
      const base = FINDINGS[i % FINDINGS.length];
      const name = base.file.split('/').pop();
      const line = base.line_start + i;
      return {
        ...base,
        id: `large-${String(i + 1).padStart(3, '0')}`,
        template_id: base.id,
        file: i % 10 === 0 ? longDir + name : `module-${i % 4}/${base.file}`,
        line_start: line,
        line_end: line,
        confidence: i % 55 === 7 ? 0.4 : base.confidence,
        suppressed: i % 40 === 5 || i % 40 === 6,
        suppression_reason: i % 40 === 5 ? 'comment' : (i % 40 === 6 ? 'feedback' : undefined),
        found_again: i % 31 === 9,
        feedback: i % 17 === 3
          ? { type: 'false_positive', comment: 'Тестовые данные', updated_at: '2026-10-05T10:40:00Z' }
          : (i % 23 === 4
            ? { type: 'fixed', comment: null, updated_at: '2026-10-05T10:40:00Z', ...(i === 4 ? { fix_status: 'confirmed' } : {}) }
            : null)
      };
    });
  }

  function preview() {
    return new URLSearchParams(window.location.search).get('report');
  }

  function dataset() {
    const mode = preview();
    if (mode === 'empty') return [];
    if (mode === 'large') return largeFindings();
    return FINDINGS;
  }

  // Отметки, поставленные в демо-режиме: id замечания → отметка или null (снята)
  const FEEDBACK_KEY = 'autoreview.mock.feedback';
  const RETURNED_KEY = 'autoreview.mock.returned-suppressions';
  const memoryStore = {};

  function readStore(key, fallback) {
    try {
      return JSON.parse(window.sessionStorage.getItem(key)) ?? memoryStore[key] ?? fallback;
    } catch (e) {
      return memoryStore[key] ?? fallback;
    }
  }

  function writeStore(key, value) {
    memoryStore[key] = value;
    try {
      window.sessionStorage.setItem(key, JSON.stringify(value));
    } catch (e) {
      // Без хранилища отметки живут до перезагрузки
    }
  }

  function withFeedback(item) {
    const marks = readStore(FEEDBACK_KEY, {});
    return Object.prototype.hasOwnProperty.call(marks, item.id) ? { ...item, feedback: marks[item.id] } : item;
  }

  // Подавления проекта демо-режима: из отметок «Ложное срабатывание» и одно старое
  const OLD_SUPPRESSION = {
    id: 'a7c1e0d2-0000-4000-8000-000000000001',
    rule_id: 'REL-001', rule_title: 'Пустой catch или потеря исключения', category: 'Reliability',
    file: 'src/main/java/app/LegacyImport.java', snippet: 'catch (IOException ignored) {}',
    comment: 'Файл удаляется в следующем релизе',
    created_by: { login: 'demo-frontend', avatar_url: null },
    created_at: '2026-09-20T08:15:00Z', source: null
  };

  // Сервер не возвращает замечания с уверенностью ниже порога
  function reportedFindings() {
    return dataset().filter(f => f.confidence >= MIN_CONFIDENCE).map(withFeedback);
  }

  function readLaunches() {
    try {
      return JSON.parse(window.sessionStorage.getItem(LAUNCHES_KEY)) ?? {};
    } catch (e) {
      return {};
    }
  }

  function saveLaunches(launches) {
    try {
      window.sessionStorage.setItem(LAUNCHES_KEY, JSON.stringify(launches));
    } catch (e) {
      // Без хранилища запуск живёт до перезагрузки страницы
    }
  }

  const memoryLaunches = {};
  const launchById = (id) => readLaunches()[id] ?? memoryLaunches[id] ?? null;

  function newId() {
    if (window.crypto?.randomUUID) return window.crypto.randomUUID();
    return 'xxxxxxxx-xxxx-4xxx-8xxx-xxxxxxxxxxxx'.replace(/x/g, () => Math.floor(Math.random() * 16).toString(16));
  }

  // Правила, выключенные в запуске (settings.rules.<ID>.enabled = false); правила с LLM в MVP и так не выполняются
  function disabledRules(settings) {
    const rules = settings?.rules ?? {};
    return Object.keys(rules).filter(id => rules[id]?.enabled === false && !LLM_RULES.includes(id));
  }

  const iso = (ms) => new Date(ms).toISOString();

  function pullRequest(number) {
    return { url: `https://github.com/${PROJECT.repo_full_name}/pull/${number}`, number, head_sha: '9f3c2a1' };
  }

  function summary(rulesDisabled, durationSec) {
    const visible = reportedFindings().filter(f => !f.suppressed);
    const by_severity = { CRITICAL: 0, HIGH: 0, MEDIUM: 0, LOW: 0, INFO: 0 };
    const by_category = { Security: 0, Reliability: 0, Performance: 0, Maintainability: 0 };
    visible.forEach(f => {
      by_severity[f.severity] += 1;
      by_category[f.category] += 1;
    });
    const hidden = reportedFindings().filter(f => f.suppressed);
    const fixed = reportedFindings().filter(f => f.found_again).length;
    return {
      suppressed: {
        comment: hidden.filter(f => f.suppression_reason === 'comment').length,
        feedback: hidden.filter(f => f.suppression_reason === 'feedback').length
      },
      fixes: { confirmed: preview() === 'large' ? 1 : 0, found_again: fixed },
      files_analyzed: 118,
      files_skipped: FILES_SKIPPED,
      findings_total: visible.length,
      by_severity,
      by_category,
      rules_disabled: rulesDisabled,
      rules_not_run_llm: LLM_RULES,
      duration_sec: durationSec
    };
  }

  // Анализ, запущенный из веба: статус и прогресс зависят от времени с запуска
  function launchedAnalysis(id, launch) {
    const elapsed = (Date.now() - launch.created_at) / 1000;
    const base = {
      id,
      project_id: launch.project_id,
      source: 'web',
      check_types: ['static'],
      is_owner: true,
      created_at: iso(launch.created_at),
      pull_request: pullRequest(launch.pull_request_number),
      settings: launch.settings,
      started_at: elapsed >= TIMELINE.ingest ? iso(launch.created_at + TIMELINE.ingest * 1000) : null,
      finished_at: null,
      progress: null,
      summary: null
    };

    if (launch.cancelled_at) {
      return { ...base, status: 'cancelled', finished_at: iso(launch.cancelled_at) };
    }
    const failAt = TIMELINE.rules + 1.5;
    if (launch.fail && elapsed >= failAt) {
      return {
        ...base,
        status: 'failed',
        finished_at: iso(launch.created_at + failAt * 1000),
        error: { code: 'analysis_failed', message: 'Анализ не выполнен. Попробуйте запустить снова' }
      };
    }
    if (elapsed >= TIMELINE.completed) {
      return {
        ...base,
        status: 'completed',
        progress: { stage: 'report', files_total: FILES_TOTAL, files_done: FILES_TOTAL },
        finished_at: iso(launch.created_at + TIMELINE.completed * 1000),
        summary: summary(disabledRules(launch.settings), TIMELINE.completed - TIMELINE.ingest)
      };
    }
    if (elapsed < TIMELINE.ingest) return { ...base, status: 'queued' };

    let stage = 'ingest';
    let filesDone = 0;
    if (elapsed >= TIMELINE.report) {
      stage = 'report';
      filesDone = FILES_TOTAL;
    } else if (elapsed >= TIMELINE.rules) {
      stage = 'rules';
      filesDone = Math.round(FILES_TOTAL * (elapsed - TIMELINE.rules) / (TIMELINE.report - TIMELINE.rules));
    } else if (elapsed >= TIMELINE.parse) {
      stage = 'parse';
    }
    return { ...base, status: 'running', progress: { stage, files_total: FILES_TOTAL, files_done: filesDone } };
  }

  // Служебное поле демо-набора не входит в ответ API
  const withoutService = ({ template_id, ...item }) => item;

  const SEVERITY_RANK = { CRITICAL: 1, HIGH: 2, MEDIUM: 3, LOW: 4, INFO: 5 };
  const byFile = (a, b) => a.file.localeCompare(b.file) || a.line_start - b.line_start;

  return {
    ANALYSIS_ID,

    // POST /analyses → 202 { id, status: 'queued', created_at, pull_request }
    start(body) {
      const id = newId();
      const launch = {
        created_at: Date.now(),
        project_id: body?.project_id ?? PROJECT.id,
        pull_request_number: body?.pull_request_number ?? 128,
        settings: body?.settings ?? {},
        fail: new URLSearchParams(window.location.search).get('analysis') === 'failed',
        cancelled_at: null
      };
      memoryLaunches[id] = launch;
      saveLaunches({ ...readLaunches(), [id]: launch });
      return { id, status: 'queued', created_at: iso(launch.created_at), pull_request: pullRequest(launch.pull_request_number) };
    },

    // GET /analyses/{id}; null — 404 (анализ не найден или удалён по сроку)
    getAnalysis(id) {
      if (preview() === 'not-found') return null;
      if (id === ANALYSIS_ID) {
        const settings = { rules: { 'SEC-005': { enabled: false } } };
        return {
          id: ANALYSIS_ID,
          project_id: PROJECT.id,
          source: 'web',
          status: 'completed',
          check_types: ['static'],
          is_owner: true,
          created_at: '2026-10-05T10:30:00Z',
          pull_request: pullRequest(128),
          settings,
          progress: { stage: 'report', files_total: FILES_TOTAL, files_done: FILES_TOTAL },
          started_at: '2026-10-05T10:30:02Z',
          finished_at: '2026-10-05T10:31:40Z',
          summary: summary(disabledRules(settings), 98)
        };
      }
      const launch = launchById(id);
      return launch ? launchedAnalysis(id, launch) : null;
    },

    // POST /analyses/{id}/cancel: отменить можно, пока анализ в очереди или выполняется
    cancel(id) {
      const analysis = this.getAnalysis(id);
      if (!analysis || !['queued', 'running'].includes(analysis.status)) return analysis;
      const launch = { ...launchById(id), cancelled_at: Date.now() };
      memoryLaunches[id] = launch;
      saveLaunches({ ...readLaunches(), [id]: launch });
      return this.getAnalysis(id);
    },

    // GET /analyses/{id}/findings: severity (несколько), category, rule_id, file, include_suppressed,
    // sort (severity | file), page, page_size
    getFindings(id, params = {}) {
      if (this.getAnalysis(id)?.status !== 'completed') return null;
      const severities = params.severity ?? [];
      const file = (params.file ?? '').toLowerCase();
      const list = reportedFindings().filter(f =>
        (params.include_suppressed || !f.suppressed)
        && (!severities.length || severities.includes(f.severity))
        && (!params.category || f.category === params.category)
        && (!params.rule_id || f.rule_id === params.rule_id)
        && (!file || f.file.toLowerCase().includes(file))
      );
      list.sort(params.sort === 'file'
        ? byFile
        : (a, b) => SEVERITY_RANK[a.severity] - SEVERITY_RANK[b.severity] || byFile(a, b));

      const pageSize = params.page_size ?? 50;
      const page = Math.max(1, params.page ?? 1);
      return {
        items: list.slice((page - 1) * pageSize, page * pageSize).map(withoutService),
        total: list.length
      };
    },

    // GET /findings/{id}: замечание + code (строки замечания и по 5 строк контекста)
    getFinding(findingId) {
      const item = reportedFindings().find(f => f.id === findingId);
      if (!item) return null;
      const code = CODE[item.template_id ?? item.id];
      const shift = item.line_start - (FINDINGS.find(f => f.id === (item.template_id ?? item.id))?.line_start ?? item.line_start);
      return { ...withoutService(item), code: code ? { start_line: code.start_line + shift, lines: code.lines } : null };
    },

    // GET /analyses/{id}/report.json — отчёт целиком, без учёта фильтров
    getReport(id) {
      const analysis = this.getAnalysis(id);
      if (!analysis) return null;
      const findings = this.getFindings(id, { include_suppressed: true, page_size: Infinity });
      return { ...analysis, findings: findings ? findings.items : [] };
    },

    // POST/DELETE /findings/{id}/feedback: type = null снимает отметку
    setFeedback(findingId, type, comment) {
      const marks = readStore(FEEDBACK_KEY, {});
      const mark = type ? { type, comment: (comment ?? '').trim() || null, updated_at: new Date().toISOString() } : null;
      writeStore(FEEDBACK_KEY, { ...marks, [findingId]: mark });
      return mark;
    },

    // GET /projects/{id}/suppressions: отметки «Ложное срабатывание» в демо-анализе и старое подавление
    getSuppressions(projectId) {
      if (projectId !== PROJECT.id) return null;
      const returned = readStore(RETURNED_KEY, []);
      const fromMarks = reportedFindings()
        .filter(f => f.feedback?.type === 'false_positive')
        .map(f => ({
          id: `sup-${f.id}`,
          rule_id: f.rule_id, rule_title: RULE_TITLES[f.rule_id] ?? '', category: f.category,
          file: f.file, snippet: f.snippet, comment: f.feedback.comment,
          created_by: { login: 'demo-frontend', avatar_url: null },
          created_at: f.feedback.updated_at ?? '2026-10-05T10:40:00Z',
          source: { analysis_id: ANALYSIS_ID, finding_id: f.id, pr_number: 128 }
        }));
      const items = [...fromMarks, OLD_SUPPRESSION].filter(item => !returned.includes(item.id));
      return { items, total: items.length };
    },

    // DELETE /suppressions/{id}: отметка на исходном замечании остаётся
    removeSuppression(id) {
      writeStore(RETURNED_KEY, [...readStore(RETURNED_KEY, []), id]);
      return null;
    },

    getProject(id) {
      return id === PROJECT.id ? PROJECT : null;
    },

    ruleTitles() {
      return RULE_TITLES;
    }
  };
})();
