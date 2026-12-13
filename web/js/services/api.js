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
    `/api/v1/projects/${encodeURIComponent(projectId)}/pull-requests/${encodeURIComponent(number)}/files`,
  // Анализ и отчёт (core/docs/analyses.md, core/docs/api.md)
  ANALYSES_ENDPOINT: '/api/v1/analyses',
  CONFIG_ENDPOINT: '/api/v1/config',
  analysisPath: (analysisId) => `/api/v1/analyses/${encodeURIComponent(analysisId)}`,
  findingPath: (findingId) => `/api/v1/findings/${encodeURIComponent(findingId)}`,
  // Отметки и подавления (#114), качество правил (#121): core/docs/api.md
  suppressionsPath: (projectId) => `/api/v1/projects/${encodeURIComponent(projectId)}/suppressions`,
  suppressionPath: (id) => `/api/v1/suppressions/${encodeURIComponent(id)}`,
  QUALITY_ENDPOINT: '/api/v1/quality'
};

// Бэкенд отдаёт замечания страницами не больше 100
const FINDINGS_MAX_PAGE_SIZE = 100;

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
  // Успешно загруженный каталог правил: страница каталога и карточка правила
  // запрашивают его несколько раз, а справочник на бэкенде меняется только миграциями
  rulesPromise: null,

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

  // 5. Выход из аккаунта и отзыв сессии в PostgreSQL.
  // CSRF запрашиваем заново: токен из стартового ответа мог устареть, а cookie
  // XSRF-TOKEN — не сохраниться (например, при cross-origin локальном запуске).
  // При 403 обновляем токен и повторяем один раз, как в sendJson().
  async logoutFromBackend() {
    this.csrfToken = null;
    await this.fetchCsrfToken();

    for (const path of BACKEND_CONFIG.LOGOUT_ENDPOINTS) {
      const send = () => {
        const headers = { 'Accept': 'application/json' };
        if (this.csrfToken) headers[this.csrfHeaderName] = this.csrfToken;
        return fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, {
          method: 'POST',
          credentials: 'include',
          headers
        });
      };

      try {
        let response = await send();
        if (response.status === 403) {
          this.csrfToken = null;
          await this.fetchCsrfToken();
          response = await send();
        }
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
    const { items } = await this.getRules();
    return defaultCheckSettings(items);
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
    if (response.status === 204) return null;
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

  // 6а. Каталог правил: GET /api/v1/rules отдаёт метаданные, enabled_by_default и
  // фактическую доступность правил (available). Описания (docs), CWE и этап берём из
  // RulesCatalog (rules-catalog.js): GET /api/v1/rules/{rule_id} пока не реализован.
  // Правило из бэкенда без локального описания тоже показывается — только с заголовком.
  withRuleDocs(rule) {
    const local = RulesCatalog.find(item => item.id === rule.id);
    return local ? { ...local, ...rule, docs: local.docs } : { ...rule, docs: null, cwe: [] };
  },

  // Неудачный запрос не кэшируется: «Повторить» на странице каталога грузит заново
  async getRules() {
    if (!this.rulesPromise) {
      this.rulesPromise = this.requestJson(BACKEND_CONFIG.RULES_ENDPOINT).then((data) => {
        const items = Array.isArray(data?.items) ? data.items.map(rule => this.withRuleDocs(rule)) : [];
        return { items, total: Number.isFinite(data?.total) ? data.total : items.length };
      });
    }
    try {
      return await this.rulesPromise;
    } catch (error) {
      this.rulesPromise = null;
      throw error;
    }
  },

  // null — правила с таким ID нет (на бэкенде это будет 404).
  // Если каталог недоступен, карточка правила открывается по локальному снимку текстов.
  async getRule(ruleId) {
    try {
      const { items } = await this.getRules();
      const found = items.find(rule => rule.id === ruleId);
      if (found) return found;
    } catch (error) {
      // Ниже — локальный снимок: доступность и примеры из него не считаются актуальными
    }
    const local = RulesCatalog.find(rule => rule.id === ruleId);
    return local ? this.withRuleDocs(local) : null;
  },

  // Тип проверки по коду правила: в ответе check-settings поля check_type нет,
  // а LLM-правила (SEC-003, REL-002) в списке настроек помечаются отдельно.
  async getRuleTypes() {
    try {
      const { items } = await this.getRules();
      return Object.fromEntries(items.map(rule => [rule.id, rule.check_type]));
    } catch (error) {
      return Object.fromEntries(RulesCatalog.map(rule => [rule.id, rule.check_type]));
    }
  },

  // 7. Анализ и отчёт: POST /analyses, GET /analyses/{id}, POST /analyses/{id}/cancel,
  // GET /analyses/{id}/findings, GET /findings/{id}, GET /analyses/{id}/report.json.
  // null — ответ 404 (анализ чужой, не найден или удалён по сроку).
  // Демо-режим ?demo=1: те же методы отвечают данными ReportMock (report-mock.js) — для показа
  // интерфейса и e2e-тестов без GitHub App. Превью ?analysis=failed и ?report=large работают только в нём.
  analysisDemo() {
    return typeof ReportMock !== 'undefined'
      && new URLSearchParams(window.location.search).get('demo') === '1';
  },

  // GET /api/v1/config: доступность LLM (llm.enabled, consent_required, model) и лимиты. null — сервер недоступен.
  async getConfig() {
    if (this.analysisDemo()) return null;
    if (!this.configPromise) {
      this.configPromise = this.requestJson(BACKEND_CONFIG.CONFIG_ENDPOINT).catch(() => {
        this.configPromise = null;
        return null;
      });
    }
    return this.configPromise;
  },

  async startAnalysis(body) {
    if (this.analysisDemo()) return ReportMock.start(body);
    const started = await this.sendJson('POST', BACKEND_CONFIG.ANALYSES_ENDPOINT, body);
    this.rememberLaunch(started.id, body);
    return this.withLaunch(started);
  },

  async getAnalysis(analysisId) {
    if (this.analysisDemo()) return ReportMock.getAnalysis(analysisId);
    if (!UUID_PATTERN.test(analysisId ?? '')) return null;
    const analysis = await this.orNull(this.requestJson(BACKEND_CONFIG.analysisPath(analysisId)));
    return analysis && this.withLaunch(analysis);
  },

  // POST /analyses/{id}/cancel — возвращает анализ с текущим статусом; завершённый анализ не меняется
  async cancelAnalysis(analysisId) {
    if (this.analysisDemo()) return ReportMock.cancel(analysisId);
    const analysis = await this.orNull(this.sendJson('POST', `${BACKEND_CONFIG.analysisPath(analysisId)}/cancel`, {}));
    return analysis && this.withLaunch(analysis);
  },

  // Настройки для «Запустить снова»: из анализа, из запомненного в этой вкладке запуска
  // или (анализ открыт по ссылке) текущие настройки проверки проекта.
  async restartSettings(analysis) {
    if (analysis.settings) return analysis.settings;
    const saved = this.launchOf(analysis.id);
    if (saved?.settings) return saved.settings;
    if (!this.analysisDemo() && UUID_PATTERN.test(analysis.project_id ?? '')) {
      try {
        return (await this.getProjectCheckSettings(analysis.project_id)).settings ?? {};
      } catch (e) {
        // Без настроек проекта бэкенд включит все статические правила
      }
    }
    return {};
  },

  // Статус анализа не содержит settings: запоминаем параметры запуска на время сессии вкладки,
  // чтобы подзаголовок показывал число правил, а повторный запуск брал те же правила.
  rememberLaunch(analysisId, body) {
    try {
      sessionStorage.setItem(`autoreview.launch.${analysisId}`, JSON.stringify({
        project_id: body?.project_id ?? null,
        pull_request_number: body?.pull_request_number ?? null,
        settings: body?.settings ?? {}
      }));
    } catch (e) {
      // Хранилище может быть недоступно (приватный режим) — повторный запуск возьмёт настройки проекта
    }
  },

  launchOf(analysisId) {
    try {
      return JSON.parse(sessionStorage.getItem(`autoreview.launch.${analysisId}`) ?? 'null');
    } catch (e) {
      return null;
    }
  },

  withLaunch(analysis) {
    if (!analysis || analysis.settings) return analysis;
    const saved = this.launchOf(analysis.id);
    return saved?.settings ? { ...analysis, settings: saved.settings } : analysis;
  },

  async orNull(request) {
    try {
      return await request;
    } catch (e) {
      if (e.status === 404) return null;
      throw e;
    }
  },

  // params: severity (массив), category, rule_id, file, include_suppressed, sort, page, page_size.
  // page_size больше 100 (например, Infinity для сводки) — все замечания, по 100 за запрос.
  async getFindings(analysisId, params = {}) {
    if (this.analysisDemo()) return ReportMock.getFindings(analysisId, params);
    const pageSize = params.page_size ?? 50;
    if (pageSize > FINDINGS_MAX_PAGE_SIZE) {
      const items = [];
      let total = 0;
      for (let page = 1; page <= 1000; page++) {
        const chunk = await this.getFindings(analysisId, { ...params, page, page_size: FINDINGS_MAX_PAGE_SIZE });
        if (!chunk) return null;
        items.push(...chunk.items);
        total = chunk.total;
        if (chunk.items.length === 0 || items.length >= total) break;
      }
      return { items, total, page: 1, page_size: items.length };
    }

    const query = new URLSearchParams();
    (params.severity ?? []).forEach(level => query.append('severity', level));
    if (params.category) query.set('category', params.category);
    if (params.rule_id) query.set('rule_id', params.rule_id);
    if (params.file) query.set('file', params.file);
    query.set('include_suppressed', String(Boolean(params.include_suppressed)));
    if (params.include_low_confidence) query.set('include_low_confidence', 'true');
    if (params.sort) query.set('sort', params.sort);
    query.set('page', String(params.page ?? 1));
    query.set('page_size', String(pageSize));
    return this.orNull(this.requestJson(`${BACKEND_CONFIG.analysisPath(analysisId)}/findings?${query}`));
  },

  // POST /findings/{id}/fix — проверенное исправление: {status, diff, message}
  async fixFinding(findingId, consent) {
    return this.sendJson('POST', `${BACKEND_CONFIG.findingPath(findingId)}/fix`, consent ? { consent: true } : {});
  },

  // Отметка к замечанию: POST — поставить или сменить (type: false_positive | fixed), DELETE — снять.
  // Ответ POST — отметка { type, comment, updated_at, fix_status? }
  async setFeedback(findingId, type, comment) {
    if (this.analysisDemo()) return ReportMock.setFeedback(findingId, type, comment);
    return this.sendJson('POST', `${BACKEND_CONFIG.findingPath(findingId)}/feedback`, { type, comment: comment || null });
  },

  async removeFeedback(findingId) {
    if (this.analysisDemo()) return ReportMock.setFeedback(findingId, null);
    return this.sendJson('DELETE', `${BACKEND_CONFIG.findingPath(findingId)}/feedback`);
  },

  // Подавления проекта: { items, total }; null — проект чужой или не найден
  async getSuppressions(projectId) {
    if (this.analysisDemo()) return ReportMock.getSuppressions(projectId);
    return this.orNull(this.requestJson(BACKEND_CONFIG.suppressionsPath(projectId)));
  },

  async removeSuppression(id) {
    if (this.analysisDemo()) return ReportMock.removeSuppression(id);
    return this.sendJson('DELETE', BACKEND_CONFIG.suppressionPath(id));
  },

  // Страница «Качество правил»: доступ только команде (GET /quality/access → { allowed }).
  // Ошибка запроса доступа считается отказом: пункт меню не показывается.
  async getQualityAccess() {
    try {
      return Boolean((await this.requestJson(`${BACKEND_CONFIG.QUALITY_ENDPOINT}/access`))?.allowed);
    } catch (e) {
      return false;
    }
  },

  qualityQuery(params) {
    const query = new URLSearchParams();
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== null && value !== '' && value !== 'all') query.set(key, String(value));
    });
    const text = query.toString();
    return text ? `?${text}` : '';
  },

  async getQualityRules(period) {
    return this.requestJson(`${BACKEND_CONFIG.QUALITY_ENDPOINT}/rules${this.qualityQuery(period)}`);
  },

  async getQualityTrend(ruleId, period) {
    return this.requestJson(`${BACKEND_CONFIG.QUALITY_ENDPOINT}/rules/${encodeURIComponent(ruleId)}/trend${this.qualityQuery(period)}`);
  },

  // Очередь разбора: type, status (new | all | решение), rule_id, from, to, page, page_size.
  // type и status передаются явно, даже all: без них бэкенд показывает новые отметки «Ложное срабатывание»
  async getQualityFeedback(params) {
    const { status, type, ...rest } = params;
    const query = this.qualityQuery(rest);
    const explicit = `type=${encodeURIComponent(type || 'false_positive')}&status=${encodeURIComponent(status || 'new')}`;
    return this.requestJson(`${BACKEND_CONFIG.QUALITY_ENDPOINT}/feedback${query ? `${query}&` : '?'}${explicit}`);
  },

  async reviewFeedback(id, status, issueUrl) {
    return this.sendJson('PUT', `${BACKEND_CONFIG.QUALITY_ENDPOINT}/feedback/${encodeURIComponent(id)}/review`,
      { status, issue_url: issueUrl || null });
  },

  async clearReview(id) {
    return this.sendJson('DELETE', `${BACKEND_CONFIG.QUALITY_ENDPOINT}/feedback/${encodeURIComponent(id)}/review`);
  },

  // CSV: rules.csv или feedback.csv; имя файла — из Content-Disposition
  async getQualityCsv(kind, params = {}) {
    const path = `${BACKEND_CONFIG.QUALITY_ENDPOINT}/export/${kind}.csv${this.qualityQuery(params)}`;
    const response = await fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, { credentials: 'include', headers: { 'Accept': 'text/csv' } });
    if (!response.ok) await this.readJson(response, `GET ${path}`);
    return { filename: this.attachmentName(response) ?? `${kind}.csv`, blob: await response.blob() };
  },

  downloadBlob(filename, blob) {
    const url = URL.createObjectURL(blob);
    const element = document.createElement('a');
    element.href = url;
    element.download = filename;
    element.style.display = 'none';
    document.body.appendChild(element);
    element.click();
    document.body.removeChild(element);
    setTimeout(() => URL.revokeObjectURL(url), 1000);
  },

  async getFinding(findingId) {
    if (this.analysisDemo()) return ReportMock.getFinding(findingId);
    return this.orNull(this.requestJson(BACKEND_CONFIG.findingPath(findingId)));
  },

  // «Скачать JSON»: { filename, text } или null. Имя файла — из Content-Disposition бэкенда
  // (report-<проект>-pr<номер>-<дата>.json); в демо-режиме — report.json.
  async getReportFile(analysisId) {
    if (this.analysisDemo()) {
      const report = ReportMock.getReport(analysisId);
      return report ? { filename: 'report.json', text: JSON.stringify(report, null, 2) } : null;
    }
    const path = `${BACKEND_CONFIG.analysisPath(analysisId)}/report.json`;
    const response = await fetch(`${BACKEND_CONFIG.BASE_URL}${path}`, {
      method: 'GET',
      credentials: 'include',
      headers: { 'Accept': 'application/json' }
    });
    if (response.status === 404) return null;
    if (!response.ok) await this.readJson(response, `GET ${path}`);
    return { filename: this.attachmentName(response) ?? 'report.json', text: await response.text() };
  },

  attachmentName(response) {
    const header = response.headers.get('Content-Disposition') ?? '';
    const encoded = header.match(/filename\*=UTF-8''([^;]+)/i);
    if (encoded) {
      try { return decodeURIComponent(encoded[1]); } catch (e) { /* ниже — обычное имя */ }
    }
    return header.match(/filename="([^"]+)"/i)?.[1] ?? null;
  },

  async getProject(projectId) {
    if (this.analysisDemo()) return this.projectsById?.get(projectId) ?? ReportMock.getProject(projectId);
    if (!this.projectsById?.has(projectId)) {
      try {
        await this.getProjects();
      } catch (e) {
        return null;
      }
    }
    return this.projectsById?.get(projectId) ?? null;
  },

  // Названия правил для отчёта: из каталога (GET /rules) с запасным списком спецификации.
  // Отчёт не должен падать из-за каталога, поэтому ошибка запроса перекрывается снимком.
  async getRuleTitles() {
    const fallback = {
      ...ReportMock.ruleTitles(),
      ...Object.fromEntries(RulesCatalog.map(rule => [rule.id, rule.title]))
    };
    try {
      const { items } = await this.getRules();
      return { ...fallback, ...Object.fromEntries(items.map(rule => [rule.id, rule.title])) };
    } catch (error) {
      return fallback;
    }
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
