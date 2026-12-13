// Page Object: «Качество правил» (#/quality, #122) — статистика отметок по правилам, динамика доли ложных
// срабатываний выбранного правила и очередь разбора отметок. Доступна только команде (GET /quality/access).
// Регламент: вики «Регламент разбора обратной связи»; API: core/docs/api.md, раздел «Качество правил».
class QualityPage extends BasePage {
  static CATEGORIES = {
    Security: 'Безопасность',
    Reliability: 'Надёжность',
    Performance: 'Производительность',
    Maintainability: 'Сопровождаемость'
  };
  static DECISIONS = {
    rule_bug: 'Ошибка правила',
    message: 'Текст замечания',
    requirements: 'Требования',
    user_wrong: 'Пользователь неправ',
    duplicate: 'Дубликат'
  };
  static LLM = {
    confirmed: 'Модель подтвердила',
    rejected: 'Модель отклонила',
    no_answer: 'Модель не ответила',
    not_checked: 'Модель не проверяла'
  };
  static TYPES = { false_positive: 'Ложное срабатывание', fixed: 'Исправлено' };
  static PAGE_SIZE = 20;

  constructor() {
    super('view-quality');
    this.rules = [];
    this.sort = { key: 'false_positive_rate', dir: 'desc' };
    this.selectedRule = null;
    this.queuePage = 1;
    this.loadId = 0;
    this.trendId = 0;
    this.queueId = 0;

    this.denied = this.$('quality-denied');
    this.content = this.$('quality-content');
    this.from = this.$('quality-from');
    this.to = this.$('quality-to');
    this.periodError = this.$('quality-period-error');
    this.totals = this.$('quality-totals');
    this.categoryFilter = this.$('quality-category');
    this.rulesStatus = this.$('quality-rules-status');
    this.rulesTable = this.$('quality-rules-table');
    this.rulesHead = this.$('quality-rules-head');
    this.rulesBody = this.$('quality-rules-body');
    this.trendCard = this.$('quality-trend');
    this.trendTitle = this.$('quality-trend-title');
    this.trendWeeks = this.$('quality-trend-weeks');
    this.trendVersions = this.$('quality-trend-versions');
    this.queueStatusFilter = this.$('quality-queue-status');
    this.queueTypeFilter = this.$('quality-queue-type');
    this.queueRuleFilter = this.$('quality-queue-rule');
    this.queueList = this.$('quality-queue-list');
    this.queueCount = this.$('quality-queue-count');
    this.queueState = this.$('quality-queue-state');
    this.queuePager = this.$('quality-queue-pager');
    this.queuePageText = this.$('quality-queue-page');
    this.queuePrev = this.$('quality-queue-prev');
    this.queueNext = this.$('quality-queue-next');
    this.exportStatus = this.$('quality-export-status');

    this.bindEvents();
  }

  bindEvents() {
    [this.from, this.to].forEach(input => input?.addEventListener('change', () => this.reload()));
    this.categoryFilter?.addEventListener('change', () => this.renderRules());
    this.rulesHead?.addEventListener('click', (e) => {
      const button = e.target.closest('button[data-sort]');
      if (button) this.toggleSort(button.dataset.sort);
    });
    this.rulesBody?.addEventListener('click', (e) => {
      if (e.target.closest('a')) return;
      const row = e.target.closest('tr[data-rule]');
      if (row) this.selectRule(row.dataset.rule);
    });
    this.rulesBody?.addEventListener('keydown', (e) => {
      if (e.key === 'Enter' && e.target.matches('tr[data-rule]')) this.selectRule(e.target.dataset.rule);
    });
    [this.queueStatusFilter, this.queueTypeFilter, this.queueRuleFilter].forEach(select =>
      select?.addEventListener('change', () => this.loadQueue(1)));
    this.queuePrev?.addEventListener('click', () => this.loadQueue(this.queuePage - 1));
    this.queueNext?.addEventListener('click', () => this.loadQueue(this.queuePage + 1));
    this.queueList?.addEventListener('submit', (e) => {
      e.preventDefault();
      const card = e.target.closest('[data-feedback]');
      if (card) this.saveReview(card);
    });
    this.queueList?.addEventListener('click', (e) => {
      const button = e.target.closest('button[data-clear-review]');
      if (button) this.clearReview(button.closest('[data-feedback]'));
    });
    this.$('quality-export-rules')?.addEventListener('click', () => this.exportCsv('rules'));
    this.$('quality-export-feedback')?.addEventListener('click', () => this.exportCsv('feedback'));
  }

  // ---------- Открытие и доступ ----------
  async open() {
    const loadId = ++this.loadId;
    this.denied.classList.add('hidden');
    this.content.classList.add('hidden');
    const allowed = await Api.getQualityAccess();
    if (loadId !== this.loadId) return;
    if (!allowed) {
      this.denied.classList.remove('hidden');
      return;
    }
    this.content.classList.remove('hidden');
    if (!this.from.value || !this.to.value) this.setDefaultPeriod();
    await this.reload();
  }

  // По умолчанию последние 90 дней, как на бэкенде
  setDefaultPeriod() {
    const day = (date) => date.toISOString().slice(0, 10);
    const today = new Date();
    this.to.value = day(today);
    this.from.value = day(new Date(today.getTime() - 89 * 86400000));
  }

  period() {
    return { from: this.from.value || undefined, to: this.to.value || undefined };
  }

  async reload() {
    this.periodError.textContent = '';
    if (this.from.value && this.to.value && this.from.value > this.to.value) {
      this.periodError.textContent = 'Начало периода позже конца';
      return;
    }
    await Promise.all([this.loadRules(), this.loadQueue(1)]);
  }

  // ---------- Таблица правил ----------
  async loadRules() {
    const loadId = this.loadId;
    this.rulesStatus.textContent = 'Загружаем статистику…';
    this.rulesStatus.classList.remove('quality-error');
    this.rulesTable.classList.add('hidden');
    let data;
    try {
      data = await Api.getQualityRules(this.period());
    } catch (error) {
      if (loadId !== this.loadId) return;
      this.rulesStatus.textContent = error.status === 422 && error.message ? error.message : 'Не удалось загрузить статистику. Попробуйте ещё раз';
      this.rulesStatus.classList.add('quality-error');
      this.totals.textContent = '';
      return;
    }
    if (loadId !== this.loadId) return;
    this.rules = Array.isArray(data?.items) ? data.items : [];
    this.renderTotals(data?.totals);
    this.renderQueueRuleOptions();
    this.renderRules();
    if (this.selectedRule) this.loadTrend(this.selectedRule);
  }

  static percent(value) {
    return value === null || value === undefined ? '—' : `${Math.round(value * 100)}%`;
  }

  renderTotals(totals) {
    if (!totals) {
      this.totals.textContent = '';
      return;
    }
    this.totals.textContent = [
      `Замечаний ${totals.findings}`,
      `ложных ${totals.false_positive}`,
      `исправленных ${totals.fixed}`,
      `доля ложных ${QualityPage.percent(totals.false_positive_rate)}`,
      `согласие с LLM ${QualityPage.percent(totals.llm_agreement)}`,
      `не разобрано ${totals.unreviewed}`
    ].join(' · ');
  }

  toggleSort(key) {
    this.sort = this.sort.key === key
      ? { key, dir: this.sort.dir === 'desc' ? 'asc' : 'desc' }
      : { key, dir: key === 'rule_id' ? 'asc' : 'desc' };
    this.renderRules();
  }

  sortedRules() {
    const category = this.categoryFilter.value;
    const { key, dir } = this.sort;
    const sign = dir === 'asc' ? 1 : -1;
    return this.rules
      .filter(rule => category === 'all' || rule.category === category)
      .sort((a, b) => {
        const x = a[key];
        const y = b[key];
        // Пустые значения (нет отметок) — всегда внизу
        if (x === null || x === undefined) return y === null || y === undefined ? a.rule_id.localeCompare(b.rule_id) : 1;
        if (y === null || y === undefined) return -1;
        const order = typeof x === 'string' ? x.localeCompare(y) : x - y;
        return sign * order || a.rule_id.localeCompare(b.rule_id);
      });
  }

  renderRules() {
    const rows = this.sortedRules();
    this.rulesHead.querySelectorAll('th[data-col]').forEach(th => {
      const active = th.dataset.col === this.sort.key;
      th.setAttribute('aria-sort', active ? (this.sort.dir === 'asc' ? 'ascending' : 'descending') : 'none');
    });
    this.rulesStatus.textContent = rows.length ? '' : 'Нет правил в выбранной категории';
    this.rulesTable.classList.toggle('hidden', rows.length === 0);
    this.rulesBody.innerHTML = rows.map(rule => `
      <tr data-rule="${Dom.escapeHtml(rule.rule_id)}" tabindex="0" class="${rule.rule_id === this.selectedRule ? 'selected' : ''}">
        <td><a href="${RuleRoute.href(rule.rule_id)}" class="quality-rule-link">${Dom.escapeHtml(rule.rule_id)}</a>
          <div class="quality-rule-title">${Dom.escapeHtml(rule.title ?? '')}</div></td>
        <td>${Dom.escapeHtml(QualityPage.CATEGORIES[rule.category] ?? rule.category)}</td>
        <td class="num">${Dom.escapeHtml(rule.findings)}</td>
        <td class="num">${Dom.escapeHtml(rule.false_positive)}</td>
        <td class="num">${Dom.escapeHtml(rule.fixed)}</td>
        <td class="num">${QualityPage.percent(rule.false_positive_rate)}</td>
        <td class="num">${QualityPage.percent(rule.llm_agreement)}</td>
        <td class="num">${Dom.escapeHtml(rule.unreviewed)}</td>
      </tr>`).join('');
  }

  // ---------- Динамика по неделям и версиям ----------
  selectRule(ruleId) {
    this.selectedRule = ruleId;
    this.rulesBody.querySelectorAll('tr[data-rule]').forEach(tr => tr.classList.toggle('selected', tr.dataset.rule === ruleId));
    this.loadTrend(ruleId);
  }

  async loadTrend(ruleId) {
    const trendId = ++this.trendId;
    this.trendCard.classList.remove('hidden');
    this.trendTitle.textContent = `Доля ложных срабатываний ${ruleId}`;
    this.trendWeeks.innerHTML = '<p class="muted-text">Загружаем…</p>';
    this.trendVersions.innerHTML = '';
    try {
      const trend = await Api.getQualityTrend(ruleId, this.period());
      if (trendId !== this.trendId) return;
      this.trendWeeks.innerHTML = this.chart(trend.by_week ?? [], 'По неделям', key => `с ${key.split('-').reverse().slice(0, 2).join('.')}`);
      this.trendVersions.innerHTML = this.chart(trend.by_version ?? [], 'По версиям анализатора', key => key || 'без версии');
    } catch (error) {
      if (trendId !== this.trendId) return;
      this.trendWeeks.innerHTML = '<p class="quality-error">Не удалось загрузить динамику правила</p>';
    }
  }

  // Столбцы — доля ложных (0–100%); без отметок столбца нет, подпись «нет отметок».
  // Подсказка по наведению и подпись для экранного диктора — числа корзины
  chart(buckets, title, label) {
    if (!buckets.length) return `<div class="quality-chart"><div class="quality-chart-title">${title}</div><p class="muted-text">Нет данных за период</p></div>`;
    const bars = buckets.map(bucket => {
      const rate = bucket.false_positive_rate;
      const height = rate === null || rate === undefined ? 0 : Math.max(2, Math.round(rate * 100));
      const text = `${label(bucket.key)}: доля ложных ${QualityPage.percent(rate)}, ложных ${bucket.false_positive}, исправленных ${bucket.fixed}, замечаний ${bucket.findings}`;
      return `
        <div class="quality-bar" title="${Dom.escapeHtml(text)}" role="listitem" aria-label="${Dom.escapeHtml(text)}">
          <div class="quality-bar-track">${rate === null || rate === undefined
            ? '<span class="quality-bar-none">нет отметок</span>'
            : `<span class="quality-bar-fill" style="height:${height}%"></span>`}</div>
          <div class="quality-bar-value">${QualityPage.percent(rate)}</div>
          <div class="quality-bar-label">${Dom.escapeHtml(label(bucket.key))}</div>
        </div>`;
    }).join('');
    return `<div class="quality-chart"><div class="quality-chart-title">${title}</div><div class="quality-bars" role="list">${bars}</div></div>`;
  }

  // ---------- Очередь разбора ----------
  renderQueueRuleOptions() {
    const current = this.queueRuleFilter.value;
    const ids = this.rules.map(rule => rule.rule_id).sort();
    this.queueRuleFilter.innerHTML = '<option value="all">Все правила</option>'
      + ids.map(id => `<option value="${Dom.escapeHtml(id)}">${Dom.escapeHtml(id)}</option>`).join('');
    this.queueRuleFilter.value = ids.includes(current) ? current : 'all';
  }

  queueParams() {
    return {
      ...this.period(),
      status: this.queueStatusFilter.value,
      type: this.queueTypeFilter.value,
      rule_id: this.queueRuleFilter.value
    };
  }

  async loadQueue(page) {
    const queueId = ++this.queueId;
    this.queuePage = Math.max(1, page);
    this.queueState.textContent = 'Загружаем отметки…';
    this.queueState.classList.remove('quality-error', 'hidden');
    let data;
    try {
      data = await Api.getQualityFeedback({ ...this.queueParams(), page: this.queuePage, page_size: QualityPage.PAGE_SIZE });
    } catch (error) {
      if (queueId !== this.queueId) return;
      this.queueList.innerHTML = '';
      this.queuePager.classList.add('hidden');
      this.queueCount.textContent = '';
      this.queueState.textContent = 'Не удалось загрузить очередь. Попробуйте ещё раз';
      this.queueState.classList.add('quality-error');
      return;
    }
    if (queueId !== this.queueId) return;
    const items = Array.isArray(data?.items) ? data.items : [];
    const total = Number(data?.total ?? items.length);
    const pages = Math.max(1, Math.ceil(total / QualityPage.PAGE_SIZE));
    this.queueState.textContent = items.length ? '' : 'Отметок нет';
    this.queueState.classList.toggle('hidden', items.length > 0);
    this.queueCount.textContent = `Отметок: ${total}`;
    this.queueList.innerHTML = items.map(item => this.queueCard(item)).join('');
    this.queuePager.classList.toggle('hidden', pages <= 1);
    this.queuePageText.textContent = `Страница ${this.queuePage} из ${pages}`;
    this.queuePrev.disabled = this.queuePage <= 1;
    this.queueNext.disabled = this.queuePage >= pages;
  }

  static llmText(item) {
    const text = QualityPage.LLM[item.llm_decision] ?? QualityPage.LLM.not_checked;
    return item.llm_confidence === null || item.llm_confidence === undefined
      ? text
      : `${text} · ${Math.round(Number(item.llm_confidence) * 100)}%`;
  }

  queueCard(item) {
    const review = item.review;
    const prUrl = item.repo && item.pr_number ? Dom.safeUrl(`https://github.com/${item.repo}/pull/${item.pr_number}`) : '';
    const pr = prUrl ? `<a href="${Dom.escapeHtml(prUrl)}" target="_blank" rel="noopener">${Dom.escapeHtml(item.repo)}#${Dom.escapeHtml(item.pr_number)}</a>` : '';
    const report = item.analysis_id ? `<a href="${ReportRoute.href(item.analysis_id)}">отчёт</a>` : '';
    const options = Object.entries(QualityPage.DECISIONS).map(([key, title]) =>
      `<option value="${key}" ${review?.status === key ? 'selected' : ''}>${title}</option>`).join('');
    const issueUrl = Dom.safeUrl(review?.issue_url);
    const reviewed = review
      ? `<p class="quality-reviewed">Решение: <b>${Dom.escapeHtml(QualityPage.DECISIONS[review.status] ?? review.status)}</b>${review.reviewer ? `, ${Dom.escapeHtml(review.reviewer)}` : ''}${review.reviewed_at ? `, ${Dom.escapeHtml(Format.dateTime(review.reviewed_at))}` : ''}${issueUrl ? ` · <a href="${Dom.escapeHtml(issueUrl)}" target="_blank" rel="noopener">задача</a>` : ''}</p>`
      : '';
    return `
      <form class="quality-card" data-feedback="${Dom.escapeHtml(item.id)}">
        <div class="quality-card-head">
          <span class="report-severity report-severity-${Dom.escapeHtml(String(item.severity ?? '').toLowerCase())}">${Dom.escapeHtml(item.severity)}</span>
          <a href="${RuleRoute.href(item.rule_id)}" class="quality-rule-link">${Dom.escapeHtml(item.rule_id)}</a>
          <span class="quality-type quality-type-${Dom.escapeHtml(item.type)}">${Dom.escapeHtml(QualityPage.TYPES[item.type] ?? item.type)}</span>
          <span class="quality-card-meta">${Dom.escapeHtml(Format.dateTime(item.updated_at ?? item.created_at))}${item.version ? ` · версия ${Dom.escapeHtml(item.version)}` : ''}</span>
        </div>
        <div class="quality-card-file">${Dom.escapeHtml(item.file)}:${Dom.escapeHtml(item.line_start)} ${pr ? `· ${pr}` : ''} ${report ? `· ${report}` : ''}</div>
        ${item.snippet ? `<pre class="quality-snippet"><code>${Dom.escapeHtml(item.snippet)}</code></pre>` : ''}
        <p class="quality-comment">${item.comment ? `Комментарий: ${Dom.escapeHtml(item.comment)}` : '<span class="muted-text">Без комментария</span>'}</p>
        <p class="quality-llm">${Dom.escapeHtml(QualityPage.llmText(item))}</p>
        ${reviewed}
        <div class="quality-review">
          <label class="visually-hidden" for="decision-${Dom.escapeHtml(item.id)}">Решение</label>
          <select class="catalog-select quality-decision" id="decision-${Dom.escapeHtml(item.id)}" name="status" required>
            <option value="" ${review ? '' : 'selected'} disabled>Выберите решение</option>${options}
          </select>
          <label class="visually-hidden" for="issue-${Dom.escapeHtml(item.id)}">Ссылка на задачу</label>
          <input class="quality-issue" id="issue-${Dom.escapeHtml(item.id)}" name="issue_url" type="url" maxlength="300"
            placeholder="Ссылка на задачу GitHub" value="${Dom.escapeHtml(review?.issue_url ?? '')}">
          <button type="submit" class="primary-btn">Сохранить решение</button>
          ${review ? '<button type="button" class="secondary-btn" data-clear-review>Вернуть в новые</button>' : ''}
        </div>
        <p class="quality-card-status text-sm" role="status" aria-live="polite"></p>
      </form>`;
  }

  async saveReview(card) {
    const status = card.querySelector('select[name="status"]').value;
    const issueUrl = card.querySelector('input[name="issue_url"]').value.trim();
    const message = card.querySelector('.quality-card-status');
    if (!status) {
      message.textContent = 'Выберите решение';
      return;
    }
    if (issueUrl && !/^https:\/\/github\.com\//.test(issueUrl)) {
      message.textContent = 'Ссылка должна вести на github.com';
      return;
    }
    await this.sendReview(card, () => Api.reviewFeedback(card.dataset.feedback, status, issueUrl), 'Решение сохранено');
  }

  async clearReview(card) {
    await this.sendReview(card, () => Api.clearReview(card.dataset.feedback), 'Отметка возвращена в новые');
  }

  // После решения список перезагружается: в фильтре «Новые» разобранная отметка уходит из очереди
  async sendReview(card, request, done) {
    const message = card.querySelector('.quality-card-status');
    const buttons = card.querySelectorAll('button');
    buttons.forEach(b => { b.disabled = true; });
    message.textContent = 'Сохраняем…';
    message.classList.remove('quality-error');
    try {
      await request();
    } catch (error) {
      buttons.forEach(b => { b.disabled = false; });
      message.textContent = error.status === 422 && error.message ? error.message : 'Не удалось сохранить решение. Попробуйте ещё раз';
      message.classList.add('quality-error');
      return;
    }
    await Promise.all([this.loadQueue(this.queuePage), this.loadRules()]);
    this.exportStatus.textContent = done;
  }

  // ---------- CSV ----------
  async exportCsv(kind) {
    this.exportStatus.textContent = 'Готовим файл…';
    const params = kind === 'rules'
      ? this.period()
      : { ...this.period(), type: this.queueTypeFilter.value, status: this.queueStatusFilter.value, rule_id: this.queueRuleFilter.value };
    try {
      const file = await Api.getQualityCsv(kind, params);
      Api.downloadBlob(file.filename, file.blob);
      this.exportStatus.textContent = '';
    } catch (error) {
      this.exportStatus.textContent = 'Не удалось выгрузить CSV. Попробуйте ещё раз';
    }
  }
}
