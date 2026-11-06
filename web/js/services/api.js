// Конфигурация подключения к Spring Boot бэкенду (core)
const BACKEND_CONFIG = {
  BASE_URL: window.AUTOREVIEW_API_BASE_URL ?? 'http://localhost:8080',
  ME_ENDPOINTS: ['/api/v1/me', '/api/v1/auth/me', '/api/auth/me', '/auth/me', '/me', '/api/me'],
  CSRF_ENDPOINTS: ['/api/v1/auth/csrf', '/csrf', '/api/csrf', '/api/auth/csrf'],
  LOGOUT_ENDPOINTS: ['/api/v1/auth/logout', '/logout', '/api/auth/logout', '/auth/logout'],
  HEALTH_ENDPOINT: '/health',
  GITHUB_OAUTH_URL: '/oauth2/authorization/github'
};

// Сервис работы с API бэкенда и данными отчётов
const Api = {
  csrfToken: null,
  csrfHeaderName: 'X-XSRF-TOKEN',

  // 1. Проверка доступности бэкенда (GET /health -> {"status":"ok"})
  async isBackendAvailable() {
    try {
      const response = await fetch(`${BACKEND_CONFIG.BASE_URL}${BACKEND_CONFIG.HEALTH_ENDPOINT}`, {
        method: 'GET'
      });
      if (!response.ok) return false;
      const data = await response.json();
      return data && data.status === 'ok';
    } catch (e) {
      return false;
    }
  },

  // 2. Получение CSRF-токена (CsrfController -> CsrfTokenResponse)
  async fetchCsrfToken() {
    for (const path of BACKEND_CONFIG.CSRF_ENDPOINTS) {
      try {
        const response = await fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, {
          method: 'GET',
          credentials: 'include',
          headers: { 'Accept': 'application/json' }
        });
        if (response.ok) {
          const data = await response.json();
          this.csrfToken = data.token || data.csrfToken || null;
          const headerName = data.headerName || data.header_name;
          if (headerName) {
            this.csrfHeaderName = headerName;
          }
          return this.csrfToken;
        }
      } catch (e) {
        // Пробуем следующий вариант маршрута
      }
    }
    return null;
  },

  // 3. Получение профиля текущего пользователя (GET /api/v1/me -> { user: ... })
  async getCurrentUser() {
    for (const path of BACKEND_CONFIG.ME_ENDPOINTS) {
      try {
        const response = await fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, {
          method: 'GET',
          credentials: 'include',
          headers: { 'Accept': 'application/json' }
        });
        if (response.ok) {
          const data = await response.json();
          // Бэкенд отдаёт профиль в обёртке { user: ... }; user = null у гостя
          if (data && Object.prototype.hasOwnProperty.call(data, 'user')) {
            return data.user;
          }
          return data;
        }
        if (response.status === 401 || response.status === 403) {
          return null;
        }
      } catch (e) {
        return null;
      }
    }
    return null;
  },

  // 4. Прямой переход на страницу входа через GitHub OAuth2
  redirectToGithubLogin() {
    window.location.href = `${BACKEND_CONFIG.BASE_URL}${BACKEND_CONFIG.GITHUB_OAUTH_URL}`;
  },

  // 5. Выход из аккаунта и отзыв сессии в PostgreSQL
  async logoutFromBackend() {
    if (!this.csrfToken) {
      await this.fetchCsrfToken();
    }

    const headers = { 'Accept': 'application/json' };
    if (this.csrfToken) {
      headers[this.csrfHeaderName] = this.csrfToken;
    }

    for (const path of BACKEND_CONFIG.LOGOUT_ENDPOINTS) {
      try {
        const response = await fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, {
          method: 'POST',
          credentials: 'include',
          headers
        });
        if (response.ok || response.status === 204) {
          this.csrfToken = null;
          return;
        }
      } catch (e) {
        // Если бэкенд остановлен, просто завершаем локальный выход
      }
    }
  },

  // 6. Настройки проверки: категории анализа и их правила.
  // Пока имитация — заменить на GET /api/v1/rules, когда метод появится в core (см. core/docs/roadmap.md).
  // Чтобы проверить обработку недоступных настроек, откройте страницу с параметром ?settings=error
  async getCheckSettings() {
    await new Promise(resolve => setTimeout(resolve, 400));

    if (new URLSearchParams(window.location.search).get('settings') === 'error') {
      throw new Error('Настройки проверки недоступны');
    }

    // available: false — правило пока нельзя включить (LLM-правила после MVP)
    return {
      categories: [
        {
          id: 'Security',
          title: 'Безопасность',
          rules: [
            { code: 'SEC-001', title: 'Секреты в коде и токены в браузерном хранилище', enabled: true },
            { code: 'SEC-002', title: 'Конкатенация данных в SQL-запросе', enabled: true },
            { code: 'SEC-003', title: 'Отсутствие авторизации для изменяющей операции', enabled: false, available: false },
            { code: 'SEC-004', title: 'XSS через небезопасный вывод HTML', enabled: true },
            { code: 'SEC-005', title: 'Слабый алгоритм хеширования или шифрования', enabled: false },
            { code: 'SEC-006', title: 'Командная инъекция', enabled: true },
            { code: 'SEC-007', title: 'Выход за пределы каталога (path traversal)', enabled: true },
            { code: 'SEC-008', title: 'Небезопасная десериализация (Java)', enabled: true },
            { code: 'SEC-009', title: 'Выполнение строки как кода: eval и new Function', enabled: true },
            { code: 'SEC-010', title: 'Небезопасная настройка CORS', enabled: true }
          ]
        },
        {
          id: 'Reliability',
          title: 'Надёжность',
          rules: [
            { code: 'REL-001', title: 'Неперехваченные исключения в асинхронном коде', enabled: true },
            { code: 'REL-002', title: 'Утечка дескрипторов файлов / потоков', enabled: false, available: false },
            { code: 'REL-003', title: 'Игнорирование ошибок NullPointerException', enabled: true },
            { code: 'REL-004', title: 'Подписки и эффекты без очистки', enabled: true },
            { code: 'REL-005', title: 'Незакрытые соединения с БД', enabled: true },
            { code: 'REL-006', title: 'Гонка состояний (Race Condition)', enabled: true },
            { code: 'REL-007', title: 'Бесконечные повторные попытки (Retry loops)', enabled: true }
          ]
        },
        {
          id: 'Performance',
          title: 'Производительность',
          rules: [
            { code: 'PERF-001', title: 'Запрос к базе данных внутри цикла (N+1)', enabled: true },
            { code: 'PERF-002', title: 'Избыточное создание тяжелых объектов', enabled: true },
            { code: 'PERF-003', title: 'Отсутствие индексации в частых запросах', enabled: true },
            { code: 'PERF-004', title: 'Блокирующий I/O в основном потоке', enabled: true },
            { code: 'PERF-005', title: 'Конкатенация строк в больших циклах', enabled: true },
            { code: 'PERF-006', title: 'Утечка памяти в замыканиях', enabled: true }
          ]
        },
        {
          id: 'Maintainability',
          title: 'Сопровождаемость',
          rules: [
            { code: 'MNT-001', title: 'Высокая цикломатическая сложность методов', enabled: true }
          ]
        }
      ]
    };
  },

  // 6а. Каталог правил и страница правила.
  // Пока имитация по данным RulesCatalog (rules-catalog.js) — заменить на GET /api/v1/rules
  // и GET /api/v1/rules/{rule_id}, когда методы появятся в core (см. core/docs/roadmap.md).
  async getRules() {
    return { items: RulesCatalog, total: RulesCatalog.length };
  },

  // null — правила с таким ID нет (на бэкенде это будет 404)
  async getRule(ruleId) {
    return RulesCatalog.find(rule => rule.id === ruleId) ?? null;
  },

  // 7. Получение замечаний отчёта
  async getReportIssues() {
    return [
      {
        id: 1,
        severity: 'CRITICAL',
        rule: 'SEC-002',
        ruleTitle: 'Конкатенация данных в SQL-запросе',
        file: 'src/main/java/app/UserRepository.java',
        line: 42,
        category: 'Безопасность',
        llmVerified: true,
        llmConfidence: 92,
        message: 'Значение из запроса вставляется в SQL напрямую: возможна SQL-инъекция.',
        howFix: 'Использовать PreparedStatement с параметром ? вместо конкатенации строки.',
        lines: [
          { num: 37, text: 'public User findById(String id) throws SQLException {', isError: false },
          { num: 38, text: '    try (Connection conn = dataSource.getConnection();', isError: false },
          { num: 39, text: '         Statement statement = conn.createStatement()) {', isError: false },
          { num: 40, text: '        ', isError: false },
          { num: 41, text: '        // id приходит из параметра запроса /users/{id}', isError: false },
          { num: 42, text: '        statement.executeQuery("SELECT * FROM users WHERE id = " + id);', isError: true },
          { num: 43, text: '        if (!rs.next()) {', isError: false },
          { num: 44, text: '            throw new NotFoundException("User " + id);', isError: false },
          { num: 45, text: '        }', isError: false },
          { num: 46, text: '        return mapUser(rs);', isError: false },
          { num: 47, text: '    }', isError: false }
        ],
        diffRemoved: [
          'Statement statement = conn.createStatement();',
          'statement.executeQuery("SELECT * FROM users WHERE id = " + id);'
        ],
        diffAdded: [
          'PreparedStatement ps = conn.prepareStatement("SELECT * FROM users WHERE id = ?");',
          'ps.setString(1, id);',
          'ResultSet rs = ps.executeQuery();'
        ]
      },
      {
        id: 2,
        severity: 'HIGH',
        rule: 'SEC-001',
        ruleTitle: 'Секреты в коде и токены в браузерном хранилище',
        file: 'src/main/java/app/JwtConfig.java',
        line: 14,
        category: 'Безопасность',
        llmVerified: true,
        llmConfidence: 88,
        message: 'JWT-секрет записан в коде строкой.',
        howFix: 'Вынесите секретные ключи в переменные окружения (Environment Variables) или секретный менеджер.',
        lines: [
          { num: 11, text: '@Configuration', isError: false },
          { num: 12, text: 'public class JwtConfig {', isError: false },
          { num: 13, text: '    // Хранение секрета в открытом виде небезопасно', isError: false },
          { num: 14, text: '    private static final String SECRET = "super_secret_jwt_key_12345";', isError: true },
          { num: 15, text: '    public String getSecret() { return SECRET; }', isError: false },
          { num: 16, text: '}', isError: false }
        ],
        diffRemoved: [
          'private static final String SECRET = "super_secret_jwt_key_12345";'
        ],
        diffAdded: [
          '@Value("${jwt.secret}")',
          'private String secret;'
        ]
      },
      {
        id: 3,
        severity: 'HIGH',
        rule: 'SEC-004',
        ruleTitle: 'XSS через небезопасный вывод HTML',
        file: 'src/main/components/CommentView.tsx',
        line: 27,
        category: 'Безопасность',
        llmVerified: true,
        llmConfidence: 95,
        message: 'Текст комментария выводится как HTML без очистки.',
        howFix: 'Используйте библиотеку DOMPurify для очистки HTML перед выводом.',
        lines: [
          { num: 24, text: 'export const CommentView = ({ comment }: Props) => {', isError: false },
          { num: 25, text: '  return (', isError: false },
          { num: 26, text: '    <div class="comment-box">', isError: false },
          { num: 27, text: '      <div dangerouslySetInnerHTML={{ __html: comment.text }} />', isError: true },
          { num: 28, text: '    </div>', isError: false },
          { num: 29, text: '  );', isError: false },
          { num: 30, text: '};', isError: false }
        ],
        diffRemoved: [
          '<div dangerouslySetInnerHTML={{ __html: comment.text }} />'
        ],
        diffAdded: [
          '<div dangerouslySetInnerHTML={{ __html: DOMPurify.sanitize(comment.text) }} />'
        ]
      },
      {
        id: 4,
        severity: 'MEDIUM',
        rule: 'PERF-001',
        ruleTitle: 'Запрос к базе данных внутри цикла',
        file: 'src/main/java/app/OrderService.java',
        line: 88,
        category: 'Производительность',
        llmVerified: true,
        llmConfidence: 91,
        message: 'Для каждого заказа выполняется отдельный запрос к БД.',
        howFix: 'Используйте пакетную выборку (batch query или оператор IN) до входа в цикл.',
        lines: [
          { num: 85, text: 'for (Long orderId : orderIds) {', isError: false },
          { num: 86, text: '    // N+1 вызовов базы данных', isError: false },
          { num: 87, text: '    Order order = orderRepository.findById(orderId);', isError: true },
          { num: 88, text: '    processOrder(order);', isError: false },
          { num: 89, text: '}', isError: false }
        ],
        diffRemoved: [
          'for (Long orderId : orderIds) {',
          '    Order order = orderRepository.findById(orderId);'
        ],
        diffAdded: [
          'List<Order> orders = orderRepository.findAllByIdIn(orderIds);',
          'for (Order order : orders) {'
        ]
      },
      {
        id: 5,
        severity: 'MEDIUM',
        rule: 'REL-004',
        ruleTitle: 'Подписки и эффекты без очистки',
        file: 'src/main/components/orders.component.ts',
        line: 35,
        category: 'Надёжность',
        llmVerified: true,
        llmConfidence: 85,
        message: 'Подписка на interval не отменяется при уничтожении компонента.',
        howFix: 'Сохраняйте Subscription и отписывайтесь в ngOnDestroy или используйте takeUntilDestroyed().',
        lines: [
          { num: 33, text: 'ngOnInit() {', isError: false },
          { num: 34, text: '  // Подписка остается активной вечно', isError: false },
          { num: 35, text: '  interval(1000).subscribe(val => this.updateData(val));', isError: true },
          { num: 36, text: '}', isError: false }
        ],
        diffRemoved: [
          'interval(1000).subscribe(val => this.updateData(val));'
        ],
        diffAdded: [
          'interval(1000).pipe(takeUntilDestroyed()).subscribe(val => this.updateData(val));'
        ]
      },
      {
        id: 6,
        severity: 'LOW',
        rule: 'MNT-001',
        ruleTitle: 'Высокая цикломатическая сложность',
        file: 'src/main/java/app/PricingService.java',
        line: 120,
        category: 'Сопровождаемость',
        llmVerified: true,
        llmConfidence: 78,
        message: 'Сложность метода calculate — 13 при пороге 10.',
        howFix: 'Разбейте метод на несколько вспомогательных функций.',
        lines: [
          { num: 118, text: 'public double calculatePrice(Order order, User user) {', isError: false },
          { num: 119, text: '    // Слишком много вложенных условий if/else', isError: false },
          { num: 120, text: '    if (user.isVip()) { if (order.isBulk()) { ... } }', isError: true },
          { num: 121, text: '    return finalPrice;', isError: false },
          { num: 122, text: '}', isError: false }
        ],
        diffRemoved: [
          'if (user.isVip()) { if (order.isBulk()) { ... } }'
        ],
        diffAdded: [
          'DiscountStrategy strategy = discountFactory.getStrategy(user, order);',
          'return strategy.apply(order.getBasePrice());'
        ]
      }
    ];
  },

  downloadFile(filename, text) {
    const element = document.createElement('a');
    element.setAttribute('href', 'data:text/plain;charset=utf-8,' + encodeURIComponent(text));
    element.setAttribute('download', filename);
    element.style.display = 'none';
    document.body.appendChild(element);
    element.click();
    document.body.removeChild(element);
  }
};
