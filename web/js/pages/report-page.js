// Page Object: «Отчёт» (#/analyses/:id) — сводка, «Не проверялись», фильтры, список замечаний, переход в карточку.
// Вёрстка — макет «03 Отчёт»; поведение и состояния — «Описание страниц», раздел 3; данные — Api в формате «3. API».
class ReportPage extends BasePage {
  static SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO'];
  static CATEGORIES = {
    Security: 'Безопасность',
    Reliability: 'Надёжность',
    Performance: 'Производительность',
    Maintainability: 'Сопровождаемость'
  };
  static SKIP_REASONS = {
    file_too_large: 'больше 1 МБ',
    parse_error: 'ошибка разбора',
    unsupported_encoding: 'неподдерживаемая кодировка',
    excluded: 'исключён настройками'
  };
  static PAGE_SIZE = 50;
  static LLM_ONLY_RULES = ['REL-002', 'SEC-003'];

  constructor(router, detailPage) {
    super('view-report');
    this.router = router;
    this.detailPage = detailPage;

    // Задаётся в app.js: «← Новая проверка»
    this.onBack = () => router.show('newCheck');

    this.analysisId = null;
    this.analysis = null;
    this.ruleTitles = {};
    this.pageItems = [];
    this.findingDetails = new Map();
    this.loadedKey = null;
    this.requestId = 0;
    this.renderId = 0;
    this.filters = this.defaultFilters();

    this.headActions = this.$('report-head-actions');
    this.meta = this.$('report-meta-info');
    this.content = this.$('report-content');
    this.notFound = this.$('report-not-found');
    this.error = this.$('report-error');
    this.stats = this.$('report-stats');
    this.summaryLine = this.$('report-summary-line');
    this.skippedList = this.$('report-skipped-list');
    this.warningBanner = this.$('report-warning-banner');
    this.noFindings = this.$('report-no-findings');
    this.findingsCard = this.$('report-findings-card');
    this.severityTrigger = this.$('filter-severity');
    this.severityMenu = this.$('filter-severity-menu');
    this.filterCategory = this.$('filter-category');
    this.filterRule = this.$('filter-rule');
    this.filterPath = this.$('filter-path-input');
    this.filterSort = this.$('filter-sort');
    this.filterSuppressed = this.$('filter-suppressed');
    this.filterLowConfidence = this.$('filter-low-confidence');
    this.filterLowConfidenceLabel = this.$('filter-low-confidence-label');
    this.tableWrapper = this.$('report-table-wrapper');
    this.tableBody = this.$('report-table-body');
    this.filterEmpty = this.$('report-filter-empty');
    this.pager = this.$('report-pager');
    this.pageText = this.$('report-page-text');
    this.pagePrev = this.$('report-page-prev');
    this.pageNext = this.$('report-page-next');
    this.countLabel = this.$('showing-count-label');

    this.renderSeverityMenu();
    this.bindEvents();
  }

  defaultFilters() {
    return { severity: [], category: 'all', rule: 'all', file: '', sort: 'severity', suppressed: false, page: 1 };
  }

  // ---------- События ----------
  bindEvents() {
    this.$('report-back-btn')?.addEventListener('click', (e) => {
      e.preventDefault();
      this.onBack();
    });
    this.$('export-json-btn')?.addEventListener('click', () => this.downloadJson());

    // Счётчики серьёзности фильтруют список
    this.stats?.addEventListener('click', (e) => {
      const card = e.target.closest('button[data-severity]');
      if (card) this.toggleSeverity(card.dataset.severity);
    });

    // Серьёзность: выпадающий список с выбором нескольких значений
    this.severityTrigger?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.setSeverityMenuOpen(this.severityMenu.classList.contains('hidden'));
    });
    this.severityMenu?.addEventListener('click', (e) => e.stopPropagation());
    this.severityMenu?.addEventListener('change', (e) => {
      if (e.target.matches('input[data-severity]')) this.toggleSeverity(e.target.dataset.severity);
    });
    this.severityMenu?.addEventListener('keydown', (e) => {
      if (e.key === 'Escape') {
        this.setSeverityMenuOpen(false);
        this.severityTrigger.focus();
      }
    });
    document.addEventListener('click', () => this.setSeverityMenuOpen(false));

    this.filterCategory?.addEventListener('change', () => this.changeFilter({ category: this.filterCategory.value }));
    this.filterRule?.addEventListener('change', () => this.changeFilter({ rule: this.filterRule.value }));
    this.filterSort?.addEventListener('change', () => this.changeFilter({ sort: this.filterSort.value }));
    this.filterSuppressed?.addEventListener('change', () => this.changeFilter({ suppressed: this.filterSuppressed.checked }));
    this.filterLowConfidence?.addEventListener('change', () => this.changeFilter({ lowConfidence: this.filterLowConfidence.checked }));

    let pathTimer = null;
    this.filterPath?.addEventListener('input', () => {
      clearTimeout(pathTimer);
      pathTimer = setTimeout(() => this.changeFilter({ file: this.filterPath.value.trim() }), 250);
    });

    this.$('reset-filters-btn')?.addEventListener('click', () => this.resetFilters());
    this.$('report-filter-empty-reset')?.addEventListener('click', () => this.resetFilters());

    this.pagePrev?.addEventListener('click', () => this.changeFilter({ page: this.filters.page - 1 }, false));
    this.pageNext?.addEventListener('click', () => this.changeFilter({ page: this.filters.page + 1 }, false));

    this.summaryLine?.addEventListener('click', (e) => {
      if (!e.target.closest('#show-skipped-btn')) return;
      e.preventDefault();
      this.toggleSkipped();
    });

    // Строка замечания кликабельна целиком; ID правила — обычная ссылка на страницу правила
    this.tableBody?.addEventListener('click', (e) => {
      if (e.target.closest('.report-rule-link')) return;
      const row = e.target.closest('tr.issue-row');
      if (!row) return;
      e.preventDefault();
      this.openFinding(row.dataset.id);
    });
    this.tableBody?.addEventListener('keydown', (e) => {
      if (e.key !== 'Enter' || !e.target.matches('tr.issue-row')) return;
      e.preventDefault();
      this.openFinding(e.target.dataset.id);
    });
  }

  // ---------- Загрузка ----------
  // route: { analysisId, query } из ReportRoute; повторный вызов с тем же адресом ничего не меняет
  async open(route, analysis, error) {
    const key = `${route.analysisId}?${route.query.toString()}`;
    if (analysis && key === this.loadedKey) return;
    const requestId = ++this.requestId;
    this.loadedKey = null;
    this.analysisId = route.analysisId;
    this.analysis = analysis;
    this.pageItems = [];
    this.findingDetails = new Map();
    this.detailPage.close();
    this.setSeverityMenuOpen(false);
    this.content.classList.add('hidden');
    this.headActions.classList.add('hidden');
    this.notFound.classList.add('hidden');
    this.meta.textContent = '';
    this.showError();

    if (error) {
      this.showError('Не удалось загрузить отчёт. Обновите страницу.', error);
      return;
    }
    if (!analysis) {
      this.showNotFound();
      return;
    }

    let project, ruleTitles, everything;
    try {
      [project, ruleTitles, everything] = await Promise.all([
        analysis.project ?? Api.getProject(analysis.project_id),
        Api.getRuleTitles(),
        Api.getFindings(analysis.id, { include_suppressed: true, page_size: Infinity })
      ]);
    } catch (error) {
      if (requestId === this.requestId) this.showError('Не удалось загрузить отчёт. Обновите страницу.', error);
      return;
    }
    if (requestId !== this.requestId) return;
    if (!everything) {
      this.showNotFound();
      return;
    }

    this.ruleTitles = ruleTitles;
    this.filters = this.filtersFromQuery(route.query);

    this.content.classList.remove('hidden');
    this.notFound.classList.add('hidden');
    this.headActions.classList.remove('hidden');
    this.renderHeader(analysis, project);
    this.renderSummary(analysis.summary);
    this.renderRuleOptions(everything.items);

    // Замечаний нет совсем — «Замечаний не найдено» и сводка
    const empty = everything.total === 0;
    this.noFindings.classList.toggle('hidden', !empty);
    this.findingsCard.classList.toggle('hidden', empty);

    this.loadedKey = key;
    if (!empty) await this.renderFindings(requestId);
  }

  // Новый запуск проверки: тот же адрес должен загрузить отчёт заново
  invalidate() {
    this.loadedKey = null;
  }

  showError(message = '', error) {
    this.error.textContent = error?.status === 401 ? 'Войдите через GitHub, чтобы открыть отчёт.' : message;
    this.error.classList.toggle('hidden', !this.error.textContent);
  }

  showNotFound() {
    this.showError();
    this.loadedKey = null;
    this.content.classList.add('hidden');
    this.headActions.classList.add('hidden');
    this.meta.textContent = '';
    this.notFound.classList.remove('hidden');
  }

  // ---------- Шапка и сводка ----------
  // Название проекта — ссылка на его настройки (подавленные замечания)
  renderHeader(analysis, project) {
    const parts = [];
    const projectId = project?.id ?? analysis.project_id;
    if (project) {
      parts.push(projectId
        ? `Проект <a class="report-project-link" href="${ProjectRoute.href(projectId)}">${Dom.escapeHtml(project.name)}</a>`
        : `Проект ${Dom.escapeHtml(project.name)}`);
    }
    if (analysis.pull_request) parts.push(`Pull Request #${Dom.escapeHtml(analysis.pull_request.number)}`);
    if (analysis.finished_at) parts.push(Format.dateTime(analysis.finished_at));
    parts.push(`анализ занял ${Format.duration(analysis.summary.duration_sec)}`);
    this.meta.innerHTML = parts.join(' · ');
  }

  renderSummary(summary) {
    const total = `
      <div class="stat-card total">
        <span class="stat-num">${Dom.escapeHtml(summary.findings_total)}</span>
        <span class="stat-label">Всего замечаний</span>
      </div>`;
    const cards = ReportPage.SEVERITIES.map(level => `
      <button type="button" class="stat-card ${level.toLowerCase()}" data-severity="${level}" aria-pressed="false">
        <span class="stat-num">${Dom.escapeHtml(summary.by_severity[level] ?? 0)}</span>
        <span class="stat-label">${level}</span>
      </button>`).join('');
    this.stats.innerHTML = total + cards;

    const categories = Object.entries(ReportPage.CATEGORIES)
      .map(([key, label]) => `<span>${label}: ${Dom.escapeHtml(summary.by_category[key] ?? 0)}</span>`)
      .join('');
    const analyzed = summary.files_analyzed;
    const skipped = summary.files_skipped.length;
    const skippedLink = skipped
      ? ' · <a href="#" id="show-skipped-btn" aria-expanded="false" aria-controls="report-skipped-list">показать пропущенные</a>'
      : '';
    this.summaryLine.innerHTML = `${categories}<span>Проверено ${Dom.escapeHtml(analyzed)} ${Format.plural(analyzed, 'файл', 'файла', 'файлов')}, пропущено ${Dom.escapeHtml(skipped)}${skippedLink}</span>`;

    this.skippedList.innerHTML = summary.files_skipped.map(item => `
      <li><span class="report-skipped-file">${Dom.escapeHtml(item.file)}</span> — ${Dom.escapeHtml(ReportPage.SKIP_REASONS[item.reason] ?? item.reason)}</li>
    `).join('');
    this.skippedList.classList.add('hidden');

    this.renderWarning(summary);
    this.renderFeedbackSummary(summary);
    this.renderLlmSummary(summary.llm);
  }

  // «Подавлено 5: комментарием в коде — 2, отметкой «Ложное срабатывание» — 3» и проверка «Исправлено»
  renderFeedbackSummary(summary) {
    const comment = Number(summary.suppressed?.comment ?? 0);
    const feedback = Number(summary.suppressed?.feedback ?? 0);
    const confirmed = Number(summary.fixes?.confirmed ?? 0);
    const again = Number(summary.fixes?.found_again ?? 0);
    const parts = [];
    if (comment + feedback > 0) {
      const details = [];
      if (comment) details.push(`комментарием в коде — ${comment}`);
      if (feedback) details.push(`отмечено ранее как ложное — ${feedback}`);
      parts.push(`<span class="report-suppressed-summary">Подавлено ${comment + feedback}: ${details.join(', ')}</span>`);
    }
    if (confirmed + again > 0) {
      parts.push(`<span class="report-fixes-summary">Исправления: подтверждено ${confirmed}, найдено снова ${again}</span>`);
    }
    if (parts.length) this.summaryLine.insertAdjacentHTML('beforeend', parts.join(''));
  }

  // Строка о работе LLM в сводке и переключатель «Показать отклонённые LLM» — только если LLM была включена
  renderLlmSummary(llm) {
    const enabled = Boolean(llm?.enabled);
    this.filterLowConfidenceLabel?.classList.toggle('hidden', !enabled);
    if (!enabled) return;
    const text = llm.available === false
      ? 'LLM была недоступна: замечания не подтверждены моделью'
      : `LLM проверила ${llm.checked ?? 0}: подтверждено ${llm.confirmed ?? 0}, отклонено ${llm.rejected ?? 0}`
        + (llm.unverified ? `, без ответа ${llm.unverified}` : '')
        + (llm.explained ? `; объяснений под код: ${llm.explained}` : '');
    this.summaryLine.insertAdjacentHTML('beforeend', `<span class="report-llm-summary">${Dom.escapeHtml(text)}</span>`);
  }

  toggleSkipped() {
    const link = this.$('show-skipped-btn');
    const open = this.skippedList.classList.toggle('hidden') === false;
    if (link) {
      link.textContent = open ? 'скрыть пропущенные' : 'показать пропущенные';
      link.setAttribute('aria-expanded', String(open));
    }
  }

  // Отметка LLM у замечания: verified=true — модель проверила (уверенность ниже 0.6 — сочла ложным), false — не смогла
  static llmBadge(item) {
    if (item.verified === true) {
      const percent = Math.round(Number(item.confidence) * 100);
      return Number(item.confidence) >= 0.6
        ? `<span class="report-llm report-llm-ok" title="Замечание подтверждено LLM">LLM ✓ ${percent}%</span>`
        : `<span class="report-llm report-llm-rejected" title="LLM считает замечание ложным">LLM: вероятно ложное · ${percent}%</span>`;
    }
    if (item.verified === false) return '<span class="report-llm" title="LLM была недоступна">LLM: не проверено</span>';
    return '';
  }

  // «Не проверялись: SEC-005 — отключено в настройках проверки; SEC-003, REL-002 — проверки с LLM, LLM в этой проверке выключена.»
  renderWarning(summary) {
    const codes = (ids) => ids.map(id => `<b>${Dom.escapeHtml(id)}</b>`).join(', ');
    const parts = [];
    if (summary.rules_disabled.length) parts.push(`${codes(summary.rules_disabled)} — отключено в настройках проверки`);
    if (summary.rules_not_run_llm.length) parts.push(`${codes(summary.rules_not_run_llm)} — проверки с LLM, LLM в этой проверке выключена`);

    this.warningBanner.classList.toggle('hidden', parts.length === 0);
    this.warningBanner.innerHTML = parts.length ? `
      <svg width="18" height="18" viewBox="0 0 18 18" fill="none" stroke="currentColor" aria-hidden="true"><circle cx="9" cy="9" r="7.5" stroke-width="1.6"></circle><path d="M9 5v5M9 12.5v.5" stroke-width="1.8" stroke-linecap="round"></path></svg>
      <span>Не проверялись: ${parts.join('; ')}.</span>` : '';
  }

  renderRuleOptions(findings) {
    const ids = [...new Set(findings.map(f => f.rule_id))].sort();
    this.filterRule.innerHTML = '<option value="all">Все</option>' +
      ids.map(id => `<option value="${Dom.escapeHtml(id)}">${Dom.escapeHtml(id)}</option>`).join('');
  }

  // ---------- Фильтры ----------
  renderSeverityMenu() {
    if (!this.severityMenu) return;
    this.severityMenu.innerHTML = ReportPage.SEVERITIES.map(level => `
      <label class="report-multiselect-option">
        <input type="checkbox" data-severity="${level}">
        <span>${level}</span>
      </label>`).join('');
  }

  setSeverityMenuOpen(open) {
    if (!this.severityMenu) return;
    this.severityMenu.classList.toggle('hidden', !open);
    this.severityTrigger.setAttribute('aria-expanded', String(open));
    if (open) this.severityMenu.querySelector('input')?.focus();
  }

  toggleSeverity(level) {
    const selected = new Set(this.filters.severity);
    if (selected.has(level)) selected.delete(level); else selected.add(level);
    this.changeFilter({ severity: ReportPage.SEVERITIES.filter(l => selected.has(l)) });
  }

  // resetPage = false — меняется только страница списка
  changeFilter(patch, resetPage = true) {
    this.filters = { ...this.filters, ...patch, ...(resetPage ? { page: 1 } : {}) };
    this.renderFindings(this.requestId);
  }

  resetFilters() {
    this.filters = this.defaultFilters();
    this.renderFindings(this.requestId);
  }

  filtersFromQuery(query) {
    const severity = query.getAll('severity').filter(level => ReportPage.SEVERITIES.includes(level));
    const category = query.get('category');
    const sort = query.get('sort');
    const page = Number.parseInt(query.get('page'), 10);
    return {
      severity: ReportPage.SEVERITIES.filter(level => severity.includes(level)),
      category: ReportPage.CATEGORIES[category] ? category : 'all',
      rule: query.get('rule') || 'all',
      file: query.get('file') ?? '',
      sort: sort === 'file' ? 'file' : 'severity',
      suppressed: query.get('suppressed') === '1',
      lowConfidence: query.get('llm') === 'all',
      page: Number.isFinite(page) && page > 1 ? page : 1
    };
  }

  queryFromFilters() {
    const f = this.filters;
    const query = new URLSearchParams();
    f.severity.forEach(level => query.append('severity', level));
    if (f.category !== 'all') query.set('category', f.category);
    if (f.rule !== 'all') query.set('rule', f.rule);
    if (f.file) query.set('file', f.file);
    if (f.sort !== 'severity') query.set('sort', f.sort);
    if (f.suppressed) query.set('suppressed', '1');
    if (f.lowConfidence) query.set('llm', 'all');
    if (f.page > 1) query.set('page', String(f.page));
    return query;
  }

  // Фильтры — в адресе страницы; без новой записи в истории, чтобы «Назад» вёл на предыдущую страницу
  syncAddress() {
    const current = ReportRoute.parse();
    if (!current || current.analysisId !== this.analysisId) return;
    const query = this.queryFromFilters();
    const href = ReportRoute.href(this.analysisId, query);
    if (window.location.hash !== href) {
      history.replaceState(history.state, '', window.location.pathname + window.location.search + href);
    }
    this.loadedKey = `${this.analysisId}?${query.toString()}`;
  }

  syncControls() {
    const f = this.filters;
    this.severityTrigger.textContent = f.severity.length ? f.severity.join(', ') : 'Все';
    this.severityMenu.querySelectorAll('input[data-severity]').forEach(input => {
      input.checked = f.severity.includes(input.dataset.severity);
    });
    this.stats.querySelectorAll('button[data-severity]').forEach(card => {
      card.setAttribute('aria-pressed', String(f.severity.includes(card.dataset.severity)));
    });
    this.filterCategory.value = f.category;
    if (![...this.filterRule.options].some(o => o.value === f.rule)) this.filters.rule = 'all';
    this.filterRule.value = this.filters.rule;
    if (document.activeElement !== this.filterPath) this.filterPath.value = f.file;
    this.filterSort.value = f.sort;
    this.filterSuppressed.checked = f.suppressed;
    if (this.filterLowConfidence) this.filterLowConfidence.checked = Boolean(f.lowConfidence);
  }

  // ---------- Список замечаний ----------
  async renderFindings(requestId) {
    if (!this.analysis) return;
    const renderId = ++this.renderId;
    const stale = () => requestId !== this.requestId || renderId !== this.renderId;
    this.syncControls();
    const f = this.filters;
    const params = {
      severity: f.severity,
      category: f.category === 'all' ? undefined : f.category,
      rule_id: f.rule === 'all' ? undefined : f.rule,
      file: f.file || undefined,
      include_suppressed: f.suppressed,
      include_low_confidence: f.lowConfidence,
      sort: f.sort,
      page: f.page,
      page_size: ReportPage.PAGE_SIZE
    };
    // «Показано N из M»: M — все замечания отчёта (подавленные — только когда они показаны)
    this.showError();
    let page, all, pages;
    try {
      [page, all] = await Promise.all([
        Api.getFindings(this.analysisId, params),
        Api.getFindings(this.analysisId, { include_suppressed: f.suppressed, include_low_confidence: f.lowConfidence, page_size: 1 })
      ]);
      if (stale()) return;
      if (!page || !all) return this.showNotFound();

      // Номер страницы из адреса больше числа страниц — показываем последнюю
      pages = Math.max(1, Math.ceil(page.total / ReportPage.PAGE_SIZE));
      if (f.page > pages) {
        page = await Api.getFindings(this.analysisId, { ...params, page: pages });
        if (stale()) return;
        if (!page) return this.showNotFound();
        this.filters.page = pages;
      }
    } catch (error) {
      if (!stale()) this.showError('Не удалось загрузить замечания. Попробуйте ещё раз.', error);
      return;
    }

    this.pageItems = page.items;
    this.syncAddress();

    const nothing = page.total === 0;
    this.tableWrapper.classList.toggle('hidden', nothing);
    this.filterEmpty.classList.toggle('hidden', !nothing);
    this.tableBody.innerHTML = page.items.map(item => this.rowTemplate(item)).join('');

    this.pager.classList.toggle('hidden', pages <= 1);
    this.pageText.textContent = `Страница ${this.filters.page} из ${pages}`;
    this.pagePrev.disabled = this.filters.page <= 1;
    this.pageNext.disabled = this.filters.page >= pages;

    this.countLabel.textContent = `Показано ${page.items.length} из ${all.total} ${Format.plural(all.total, 'замечания', 'замечаний', 'замечаний')}`;
  }

  rowTemplate(item) {
    const level = Dom.escapeHtml(item.severity);
    const name = item.file.split('/').pop();
    const shortPath = name === item.file ? item.file : `…/${name}`;
    const feedback = FeedbackLabels.html(item, 'report-feedback');
    const llm = ReportPage.llmBadge(item);
    return `
      <tr class="issue-row" data-id="${Dom.escapeHtml(item.id)}" tabindex="0">
        <td><span class="report-severity report-severity-${level.toLowerCase()}">${level}</span></td>
        <td>
          <a class="report-rule-link" href="${RuleRoute.href(item.rule_id)}">${Dom.escapeHtml(item.rule_id)}</a>
          <div class="report-rule-title">${Dom.escapeHtml(this.ruleTitles[item.rule_id] ?? '')}</div>
        </td>
        <td class="report-file" title="${Dom.escapeHtml(item.file)}">${Dom.escapeHtml(shortPath)}:${Dom.escapeHtml(item.line_start)}</td>
        <td class="report-message"><a href="#" class="report-message-link" tabindex="-1">${Dom.escapeHtml(item.message)}</a>${llm}${feedback}</td>
        <td class="report-open"><a href="#" class="report-open-link" tabindex="-1">Открыть<svg width="14" height="14" viewBox="0 0 14 14" fill="none" aria-hidden="true"><path d="M5 3l4 4-4 4" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round"></path></svg></a></td>
      </tr>
    `;
  }

  // ---------- Карточка замечания (боковая панель, экран 4) ----------
  // Панель листает замечания в порядке списка с текущими фильтрами; код берётся из GET /findings/{id}
  openFinding(findingId) {
    const index = this.pageItems.findIndex(item => item.id === findingId);
    if (index === -1) return;
    this.prepareFix();
    this.prepareFeedback();

    const details = this.findingDetails;
    this.detailPage.open(this.pageItems.map(item => this.toPanelIssue(item)), index, async id => {
      if (details.has(id)) return details.get(id);
      const finding = await Api.getFinding(id);
      if (!finding) return null;
      const issue = this.toPanelIssue(finding);
      details.set(id, issue);
      return issue;
    });
  }

  // «Предложить исправление» (UC-6): нужна LLM на сервере; LLM-правила повторно без модели не проверить.
  // Если проверка шла без LLM, а модель облачная, перед запросом нужно согласие на передачу кода.
  async prepareFix() {
    const config = await Api.getConfig();
    const llm = config?.llm;
    const consentRequired = Boolean(llm?.consent_required) && !this.analysis?.summary?.llm?.enabled;
    this.detailPage.fixOptions = issue => (!llm?.enabled || ReportPage.LLM_ONLY_RULES.includes(issue.rule))
      ? null : { consentRequired };
    this.detailPage.requestFix = (id, consent) => Api.fixFinding(id, consent);
    const current = this.detailPage.issues[this.detailPage.currentIndex];
    if (current && this.detailPage.isOpen()) this.detailPage.renderFix(current);
  }

  // «Оценка замечания» (#116): ставит только владелец анализа; после отметки обновляем строку списка
  prepareFeedback() {
    this.detailPage.canMark = () => Boolean(this.analysis) && this.analysis.is_owner !== false;
    this.detailPage.saveFeedback = (id, type, comment) => (type ? Api.setFeedback(id, type, comment) : Api.removeFeedback(id));
    this.detailPage.onFeedbackChange = (id, feedback) => this.applyFeedback(id, feedback);
  }

  applyFeedback(id, feedback) {
    const cached = this.findingDetails.get(id);
    if (cached) cached.feedback = feedback;
    const item = this.pageItems.find(finding => finding.id === id);
    if (!item) return;
    item.feedback = feedback;
    const row = [...this.tableBody.querySelectorAll('tr.issue-row')].find(tr => tr.dataset.id === String(id));
    if (!row) return;
    const selected = row.classList.contains('selected');
    row.outerHTML = this.rowTemplate(item);
    if (selected) [...this.tableBody.querySelectorAll('tr.issue-row')].find(tr => tr.dataset.id === String(id))?.classList.add('selected');
  }

  // Переходник к формату боковой панели
  toPanelIssue(item) {
    const code = item.code;
    const lines = code
      ? code.lines.map((text, i) => {
        const num = code.start_line + i;
        return { num, text, isError: num >= item.line_start && num <= item.line_end };
      })
      : [];
    return {
      id: item.id,
      severity: item.severity,
      rule: item.rule_id,
      ruleTitle: this.ruleTitles[item.rule_id] ?? '',
      file: item.file,
      line: item.line_start,
      category: ReportPage.CATEGORIES[item.category] ?? item.category,
      message: item.message,
      howFix: item.recommendation,
      suggestedFix: item.suggested_fix ?? null,
      snippet: item.snippet,
      feedback: item.feedback ?? null,
      found_again: Boolean(item.found_again),
      suppressed: Boolean(item.suppressed),
      suppression_reason: item.suppression_reason,
      lines
    };
  }

  // ---------- «Скачать JSON» — отчёт целиком, без учёта фильтров ----------
  async downloadJson() {
    const requestId = this.requestId;
    this.showError();
    try {
      const file = await Api.getReportFile(this.analysisId);
      if (requestId !== this.requestId) return;
      if (!file) return this.showNotFound();
      Api.downloadFile(file.filename, file.text);
    } catch (error) {
      if (requestId === this.requestId) this.showError('Не удалось скачать отчёт. Попробуйте ещё раз.', error);
    }
  }
}
