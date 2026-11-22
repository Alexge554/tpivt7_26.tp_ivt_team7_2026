// Конфигурация подключения к Spring Boot бэкенду (core)
const BACKEND_CONFIG = {
  BASE_URL: window.AUTOREVIEW_API_BASE_URL ?? 'http://localhost:8080',
  ME_ENDPOINTS: ['/api/v1/me', '/api/v1/auth/me', '/api/auth/me', '/auth/me', '/me', '/api/me'],
  CSRF_ENDPOINTS: ['/api/v1/auth/csrf', '/csrf', '/api/csrf', '/api/auth/csrf'],
  LOGOUT_ENDPOINTS: ['/api/v1/auth/logout', '/logout', '/api/auth/logout', '/auth/logout'],
  HEALTH_ENDPOINT: '/health',
  RULES_ENDPOINT: '/api/v1/rules',
  PROJECTS_ENDPOINT: '/api/v1/projects',
  REPOSITORIES_ENDPOINT: '/api/v1/github/repositories',
  GITHUB_OAUTH_URL: '/oauth2/authorization/github',
  // Настройки проверки принадлежат проекту: GET /api/v1/projects/{id}/check-settings
  checkSettingsPath: (projectId) => `/api/v1/projects/${encodeURIComponent(projectId)}/check-settings`,
  pullRequestsPath: (projectId) => `/api/v1/projects/${encodeURIComponent(projectId)}/pull-requests`,
  // Предпросмотр файлов выбранного PR: GET /api/v1/projects/{id}/pull-requests/{number}/files
  pullRequestFilesPath: (projectId, number) =>
    `/api/v1/projects/${encodeURIComponent(projectId)}/pull-requests/${encodeURIComponent(number)}/files`
};

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

// Категории в порядке отображения: ключ RuleCategory на бэкенде → русское название
const CHECK_CATEGORIES = [
  ['Security', 'Безопасность'],
  ['Reliability', 'Надёжность'],
  ['Performance', 'Производительность'],
  ['Maintainability', 'Сопровождаемость']
];

// Ответ GET /rules → формат ответа GET /check-settings для проекта без сохранённого выбора.
// В каталоге available означает готовность правила к выполнению, а не возможность выбора
// (см. core/docs/api.md), поэтому выбираемость здесь определяет check_type: в MVP доступны
// только статические правила, LLM-правила (SEC-003, REL-002) показываются недоступными.
function defaultCheckSettings(items) {
  const settings = { rules: {} };

  const categories = CHECK_CATEGORIES.map(([id, title]) => {
    const rules = items
      .filter((rule) => rule.category === id)
      .map((rule) => {
        const selectable = rule.check_type === 'static';
        const enabled = selectable && rule.enabled_by_default !== false;
        return {
          code: rule.id,
          title: rule.title,
          enabled,
          available: selectable,
          execution_available: rule.available === true
        };
      });

    // settings.rules содержит только отключённые статические правила — как у бэкенда
    // (LLM-правила в настройки запуска не входят)
    rules.forEach((rule) => {
      if (rule.available && !rule.enabled) settings.rules[rule.code] = { enabled: false };
    });

    const selected = rules.filter((rule) => rule.enabled).length;
    const selectable = rules.filter((rule) => rule.available).length;
    return {
      id,
      title,
      enabled: selected > 0,
      partial: selected > 0 && selected < selectable,
      rules
    };
  });

  return { categories, settings };
}

// Сервис работы с API бэкенда и данными отчётов
const Api = {
  csrfToken: null,
  csrfHeaderName: 'X-XSRF-TOKEN',
  // Проекты, загруженные для выбора: нужны отчёту, чтобы показать название проекта
  projectsById: null,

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

  // 6. Настройки проверки: категории анализа, правила и их доступность.
  // Данные приходят с бэкенда (core):
  // - для своего проекта — GET /api/v1/projects/{id}/check-settings
  //   (категории, текущий выбор, настройки для будущего запуска, рекомендация);
  // - пока в вебе демонстрационный список проектов без UUID — значения по умолчанию
  //   строятся из каталога GET /api/v1/rules, чтобы панель показывала актуальные
  //   правила и enabled_by_default из БД, а не зашитый в JS список.
  //
  // Демонстрация состояния ошибки без остановки бэкенда: ?settings=error
  async getCheckSettings(projectId) {
    if (new URLSearchParams(window.location.search).get('settings') === 'error') {
      throw new Error('Настройки проверки недоступны');
    }

    return projectId
      ? this.getProjectCheckSettings(projectId)
      : this.getDefaultCheckSettings();
  },

  async getProjectCheckSettings(projectId) {
    return this.requestJson(BACKEND_CONFIG.checkSettingsPath(projectId));
  },

  async getDefaultCheckSettings() {
    const { items } = await this.requestJson(BACKEND_CONFIG.RULES_ENDPOINT);
    return defaultCheckSettings(Array.isArray(items) ? items : []);
  },

  // 6в. Проекты, репозитории и Pull Request.
  async getProjects() {
    const data = await this.requestJson(`${BACKEND_CONFIG.PROJECTS_ENDPOINT}?page_size=100`);
    const items = Array.isArray(data?.items) ? data.items : [];
    this.projectsById = new Map(items.map(project => [project.id, project]));
    return data;
  },

  async getGithubRepositories() {
    return this.requestJson(BACKEND_CONFIG.REPOSITORIES_ENDPOINT);
  },

  // q — поиск по номеру/названию PR; пустой запрос означает весь список
  async getPullRequests(projectId, query = '') {
    const params = new URLSearchParams();
    const search = String(query ?? '').trim();
    if (search) params.set('q', search);
    const suffix = params.toString() ? `?${params}` : '';
    return this.requestJson(`${BACKEND_CONFIG.pullRequestsPath(projectId)}${suffix}`);
  },

  // POST /api/v1/projects — создать проект с привязкой к репозиторию
  async createProject(name, repoFullName) {
    return this.sendJson('POST', BACKEND_CONFIG.PROJECTS_ENDPOINT, {
      name,
      repo_full_name: repoFullName
    });
  },

  // 6б. Сохранение выбора категорий: PUT /check-settings.
  // PUT сбрасывает индивидуальный выбор правил, поэтому ответ нужно отрисовать заново.
  async saveCheckSettings(projectId, categories) {
    return this.sendJson('PUT', BACKEND_CONFIG.checkSettingsPath(projectId), { categories });
  },

  // Запрос с CSRF-токеном: перед отправкой берём свежий токен,
  // при 403 обновляем пару cookie/header и повторяем один раз.
  async sendJson(method, path, payload) {
    this.csrfToken = null;
    await this.fetchCsrfToken();

    const send = () => {
      const headers = {
        'Accept': 'application/json',
        'Content-Type': 'application/json'
      };
      if (this.csrfToken) headers[this.csrfHeaderName] = this.csrfToken;

      return fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, {
        method,
        credentials: 'include',
        headers,
        body: JSON.stringify(payload)
      });
    };

    let response = await send();
    if (response.status === 403) {
      this.csrfToken = null;
      await this.fetchCsrfToken();
      response = await send();
    }
    return this.readJson(response, `${method} ${path}`);
  },

  // 6в. Файлы выбранного Pull Request для блока «Файлы Pull Request».
  // Для своего проекта (UUID) — GET /projects/{id}/pull-requests/{number}/files в core.
  // Пока список проектов в вебе демонстрационный (без UUID) или в адресе задан ?pr_files=…,
  // ответ берётся из PrFilesMock (pr-files-mock.js) в том же формате.
  // Ошибка — Error с полями status и code из {"error":{"code","message"}} бэкенда.
  async getPullRequestFiles(projectId, number) {
    const mockState = typeof PrFilesMock !== 'undefined' && PrFilesMock.state();
    if (!UUID_PATTERN.test(projectId ?? '') || mockState) {
      if (typeof PrFilesMock === 'undefined') {
        throw new Error('Предпросмотр файлов PR недоступен');
      }
      return PrFilesMock.get(number);
    }
    return this.requestJson(BACKEND_CONFIG.pullRequestFilesPath(projectId, number));
  },

  // Общий разбор ответа: успешный JSON или ошибка в формате бэкенда
  // {"error":{"code":"…","message":"…","details":{}}}
  async readJson(response, action) {
    if (response.ok) return response.json();

    let body = null;
    try { body = await response.json(); } catch (e) { /* тело может быть пустым */ }
    const error = new Error(body?.error?.message ?? `${action}: ${response.status}`);
    error.status = response.status;
    error.code = body?.error?.code ?? null;
    error.details = body?.error?.details ?? null;
    throw error;
  },

  // Общий GET для ответов с бэкенда
  async requestJson(path) {
    const response = await fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, {
      method: 'GET',
      credentials: 'include',
      headers: { 'Accept': 'application/json' }
    });
    return this.readJson(response, `GET ${path}`);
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
    return this.projectsById?.get(projectId) ?? ReportMock.getProject(projectId);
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
