// Page Object: «Страница правила» — шапка с метаданными, примеры «Плохо / Хорошо», условия, исключения, рекомендация.
// Вёрстка по макету «06 Страница правила»; тексты — из спецификации проверок (RulesCatalog).
class RuleDetailPage extends BasePage {
  constructor() {
    super('view-rule-detail');
    this.content = this.$('rule-detail-content');
    this.notFound = this.$('rule-not-found');
    this.notFoundTitle = this.$('rule-not-found-title');
    this.notFoundText = this.$('rule-not-found-text');
    this.prevBtn = this.$('rule-prev-btn');
    this.nextBtn = this.$('rule-next-btn');
  }

  // Длинные названия платформ — как в шапке макета
  static PLATFORMS = {
    java: 'Java (Spring)',
    ts_backend: 'TS-бэкенд (Express)',
    react: 'React',
    angular: 'Angular'
  };

  static CATEGORIES = {
    Security: 'Безопасность',
    Reliability: 'Надёжность',
    Performance: 'Производительность',
    Maintainability: 'Сопровождаемость'
  };

  // Плашка LLM-правила: LLM в проекте реализована, поэтому текст зависит от её
  // доступности на сервере (available в GET /api/v1/rules).
  static LLM_BANNER_LEAD = 'Правило выполняется с LLM.';
  static LLM_BANNER = 'Модель подтверждает замечания и готовит объяснения; проверки с LLM включаются при запуске анализа.';
  static LLM_OFF_LEAD = 'LLM на сервере не настроена.';
  static LLM_OFF_TEXT = 'Правило сейчас не выполнится. Когда LLM будет настроена, включите проверки с LLM при запуске анализа.';

  async open(ruleId) {
    // Навигация «пред./след.» не должна мешать карточке: без каталога она просто скрыта
    const catalog = Api.getRules().catch(() => ({ items: [] }));
    const rule = await Api.getRule(ruleId);
    if (!rule) {
      this.renderNotFound(ruleId);
      return;
    }
    this.renderRule(rule);
    const { items } = await catalog;
    const index = items.findIndex(item => item.id === rule.id);
    this.renderNavButton(this.prevBtn, items[index - 1], id => `← ${id}`);
    this.renderNavButton(this.nextBtn, items[index + 1], id => `${id} →`);
  }

  // Кнопки «← SEC-001» / «SEC-003 →»: у первого и последнего правила соответствующей кнопки нет
  renderNavButton(btn, rule, label) {
    if (!btn) return;
    btn.classList.toggle('hidden', !rule);
    if (!rule) return;
    btn.textContent = label(rule.id);
    btn.href = RuleRoute.href(rule.id);
  }

  renderNotFound(ruleId) {
    this.content.innerHTML = '';
    this.content.classList.add('hidden');
    this.prevBtn?.classList.add('hidden');
    this.nextBtn?.classList.add('hidden');
    this.notFoundTitle.textContent = `Правило ${ruleId} не найдено`;
    this.notFoundText.textContent = 'Возможно, в адресе ошибка или правило переименовано. Найдите нужное правило в каталоге по ID или названию.';
    this.notFound.classList.remove('hidden');
  }

  renderRule(rule) {
    this.notFound.classList.add('hidden');
    this.content.classList.remove('hidden');

    // Правило есть в каталоге GET /rules, но описание ещё не добавлено в RulesCatalog
    const d = rule.docs;
    if (!d) {
      this.content.innerHTML = [
        this.headerCard(rule),
        this.card('Описание', this.paragraphs([
          'Подробное описание, примеры и рекомендация для этого правила ещё готовятся. Категория, платформы и доступность уже приходят из каталога GET /api/v1/rules.'
        ]))
      ].join('');
      return;
    }

    this.content.innerHTML = [
      this.headerCard(rule),
      this.card('Что проверяем', this.paragraphs(d.what)),
      d.examples?.length ? this.card('Примеры', d.examples.map(ex => this.exampleGroup(ex)).join('')) : '',
      this.card('Зачем нужна эта проверка', this.paragraphs(d.why)),
      this.card('Условия срабатывания', this.list(d.conditions) + this.keyFormats(d.key_formats)),
      this.card('Когда не срабатывает', this.list(d.except)),
      this.llmRoleVisible(rule) ? this.card('Роль LLM', this.llmRoleBody(rule)) : '',
      this.limitations(d.limitations),
      this.card('Рекомендация', this.paragraphs([d.recommendation]), 'rule-recommendation-card')
    ].join('');
  }

  // «Ограничения MVP»: что анализатор пока не проверяет (страницы требований к правилам на вики)
  limitations(value) {
    const items = (Array.isArray(value) ? value : [value]).filter(text => text && text.trim());
    return items.length ? this.card('Ограничения MVP', this.paragraphs(items)) : '';
  }

  // «Роль LLM» показывается у LLM-правил и у статических, где модель
  // делает больше, чем объяснение и патч (вики «Правила: каталог и страница правила», п. 4.1(9))
  llmRoleVisible(rule) {
    if (rule.check_type === 'llm') return Boolean(rule.docs?.llm_role);
    return Boolean(rule.docs?.llm_role) && !/^\s*Только объяснение и патч/i.test(rule.docs.llm_role);
  }

  llmRoleBody(rule) {
    return this.paragraphs([rule.docs.llm_role]);
  }

  // Шапка: ID и название, плашка LLM-правила, строка метаданных
  headerCard(rule) {
    const severity = Dom.escapeHtml(String(rule.default_severity ?? '').toUpperCase());
    const isLlm = rule.check_type === 'llm';
    const category = RuleDetailPage.CATEGORIES[rule.category] ?? rule.category;
    const platforms = rule.platforms
      .map(platform => RuleDetailPage.PLATFORMS[platform] ?? platform)
      .join(', ');
    const severityNote = this.severityDetail(rule.severity_note);
    const cweItems = rule.cwe ?? [];
    const cwe = cweItems.map(item => this.cweLink(item)).join(', ');

    return `
      <section class="rule-card rule-main-card">
        <h1 class="rule-title">
          <span class="rule-title-id">${Dom.escapeHtml(rule.id)}</span>
          <span class="rule-title-text">${Dom.escapeHtml(rule.title)}</span>
        </h1>
        <div class="rule-meta">
          ${this.metaItem('Категория', Dom.escapeHtml(category))}
          ${this.metaItem('Тип проверки', `<span class="rule-type-badge rule-type-badge--${isLlm ? 'llm' : 'static'}">${isLlm ? 'LLM' : 'Код · Статическая'}</span>`)}
          ${RuleStatus.of(rule) ? this.metaItem('Статус', RuleStatus.badge(rule)) : ''}
          ${this.metaItem('Платформы', Dom.escapeHtml(platforms))}
          ${this.metaItem('Серьёзность', `
            <div class="rule-severity-line">
              <span class="rule-severity rule-severity-${severity.toLowerCase()}">${severity}</span>
              ${severityNote ? `<span class="rule-severity-note">${Dom.escapeHtml(severityNote)}</span>` : ''}
            </div>
          `)}
          ${cweItems.length ? this.metaItem('CWE', `<span class="rule-cwe-list">${cwe}</span>`) : ''}
        </div>
        ${isLlm ? this.llmBanner(rule) : ''}
        ${!isLlm && RuleStatus.of(rule) ? `<p class="rule-mvp-line">${Dom.escapeHtml(RuleStatus.of(rule).text)}</p>` : ''}
      </section>
    `;
  }

  // Плашка LLM-правила: включена ли LLM на сервере (available в GET /rules)
  llmBanner(rule) {
    const available = rule.available === true;
    const lead = available ? RuleDetailPage.LLM_BANNER_LEAD : RuleDetailPage.LLM_OFF_LEAD;
    const text = available ? RuleDetailPage.LLM_BANNER : RuleDetailPage.LLM_OFF_TEXT;
    return `<div class="rule-llm-banner"><strong>${Dom.escapeHtml(lead)}</strong> ${Dom.escapeHtml(text)}</div>`;
  }

  metaItem(label, value) {
    return `
      <div class="rule-meta-item">
        <span class="rule-meta-label">${Dom.escapeHtml(label)}</span>
        <div class="rule-meta-value">${value}</div>
      </div>
    `;
  }

  // «Серьёзность по умолчанию HIGH; MEDIUM, если...» → «MEDIUM, если...»
  severityDetail(note) {
    if (!note) return '';
    if (/^Серьёзность(?: по умолчанию)?\s+(CRITICAL|HIGH|MEDIUM|LOW|INFO)\.?$/.test(note)) return '';

    const match = /^Серьёзность(?: по умолчанию)?\s+(CRITICAL|HIGH|MEDIUM|LOW|INFO)[;.]\s*(.+)$/.exec(note);
    const detail = match ? match[2] : note.replace(/^Серьёзность\s+/, '');
    return detail.replace(/\.$/, '').trim();
  }

  cweLink(item) {
    const number = /(\d+)/.exec(item)?.[1];
    const text = Dom.escapeHtml(item);
    if (!number) return `<span>${text}</span>`;
    return `<a class="rule-cwe-link" href="https://cwe.mitre.org/data/definitions/${number}.html" target="_blank" rel="noopener noreferrer">${text}</a>`;
  }

  card(title, body, extraClass = '') {
    return `
      <section class="rule-card ${extraClass}">
        <h2>${Dom.escapeHtml(title)}</h2>
        ${body}
      </section>
    `;
  }

  paragraphs(items) {
    return (items || []).filter(Boolean).map(text => `<p>${this.inline(text)}</p>`).join('');
  }

  list(items) {
    if (!items?.length) return '';
    return `<ul class="rule-list">${items.map(text => `<li>${this.inline(text)}</li>`).join('')}</ul>`;
  }

  exampleGroup(example) {
    return `
      <div class="example-group">
        <div class="example-lang">${Dom.escapeHtml(example.platform)}</div>
        <div class="example-grid">
          ${this.exampleBox('bad', '✕ Плохо', example.bad)}
          ${this.exampleBox('good', '✓ Хорошо', example.good)}
        </div>
        ${example.note ? `<p class="example-note">${this.inline(example.note)}</p>` : ''}
      </div>
    `;
  }

  exampleBox(kind, label, code) {
    return `
      <div class="example-box ${kind}">
        <div class="example-header">${label}</div>
        <pre class="example-code"><code>${this.highlight(code)}</code></pre>
      </div>
    `;
  }

  // Таблица «Известные форматы ключей» (есть только у SEC-001)
  keyFormats(rows) {
    if (!rows?.length) return '';
    const body = rows.map(row => `
      <tr>
        <td>${Dom.escapeHtml(row.format)}</td>
        <td>${this.inline(row.how)}</td>
        <td><code class="rule-inline-code">${Dom.escapeHtml(row.example)}</code></td>
      </tr>
    `).join('');
    return `
      <div class="rule-table-title">Известные форматы ключей</div>
      <div class="rule-table-wrapper">
        <table class="rule-table">
          <thead><tr><th scope="col">Формат</th><th scope="col">Как распознаётся</th><th scope="col">Пример значения</th></tr></thead>
          <tbody>${body}</tbody>
        </table>
      </div>
    `;
  }

  // Текст с фрагментами кода в обратных кавычках: `код` → <code>
  inline(text) {
    return Dom.escapeHtml(text).replace(/`([^`]+)`/g, '<code class="rule-inline-code">$1</code>');
  }

  // Подсветка строковых литералов в примерах, как на макете
  highlight(code) {
    const stringLiteral = /"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|`(?:\\.|[^`\\])*`/g;
    let html = '';
    let last = 0;
    for (const match of code.matchAll(stringLiteral)) {
      html += Dom.escapeHtml(code.slice(last, match.index));
      html += `<span class="code-string">${Dom.escapeHtml(match[0])}</span>`;
      last = match.index + match[0].length;
    }
    return html + Dom.escapeHtml(code.slice(last));
  }
}
