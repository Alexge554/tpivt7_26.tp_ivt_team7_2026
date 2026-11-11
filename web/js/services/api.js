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

  // 7. Анализ и отчёт — формат «3. API». Пока имитация (ReportMock, report-mock.js) — заменить на
  // POST /api/v1/analyses, GET /api/v1/analyses/{id}, POST /api/v1/analyses/{id}/cancel, GET /api/v1/analyses/{id}/findings,
  // GET /api/v1/findings/{id}, GET /api/v1/analyses/{id}/report.json и GET /api/v1/projects/{id},
  // когда методы появятся в core. null — ответ 404.
  async startAnalysis(body) {
    return ReportMock.start(body);
  },

  async getAnalysis(analysisId) {
    return ReportMock.getAnalysis(analysisId);
  },

  // POST /analyses/{id}/cancel — возвращает анализ с новым статусом
  async cancelAnalysis(analysisId) {
    return ReportMock.cancel(analysisId);
  },

  // params: severity (массив), category, rule_id, file, include_suppressed, sort, page, page_size
  async getFindings(analysisId, params) {
    return ReportMock.getFindings(analysisId, params);
  },

  async getFinding(findingId) {
    return ReportMock.getFinding(findingId);
  },

  async getReportJson(analysisId) {
    return ReportMock.getReport(analysisId);
  },

  async getProject(projectId) {
    return ReportMock.getProject(projectId);
  },

  // Названия правил для отчёта: из каталога (GET /rules) с запасным списком спецификации
  async getRuleTitles() {
    const { items } = await this.getRules();
    return { ...ReportMock.ruleTitles(), ...Object.fromEntries(items.map(rule => [rule.id, rule.title])) };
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
