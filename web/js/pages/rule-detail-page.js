// Page Object: «Страница правила» — описание, примеры «Плохо / Хорошо», условия, исключения, рекомендация.
// Вёрстка по макету «06 Страница правила»; тексты — из спецификации проверок (RulesCatalog).
class RuleDetailPage extends BasePage {
  constructor() {
    super('view-rule-detail');
    this.content = this.$('rule-detail-content');
    this.notFound = this.$('rule-not-found');
    this.notFoundText = this.$('rule-not-found-text');
    this.prevBtn = this.$('rule-prev-btn');
    this.nextBtn = this.$('rule-next-btn');
  }

  static PLATFORMS = { java: 'Java', ts_backend: 'TS-бэкенд', react: 'React', angular: 'Angular' };
  static CATEGORIES = {
    Security: 'Безопасность',
    Reliability: 'Надёжность',
    Performance: 'Производительность',
    Maintainability: 'Сопровождаемость'
  };

  async open(ruleId) {
    const [rule, { items }] = await Promise.all([Api.getRule(ruleId), Api.getRules()]);
    if (!rule) {
      this.renderNotFound(ruleId);
      return;
    }
    this.renderRule(rule);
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
    this.notFoundText.textContent = `Правила «${ruleId}» нет в каталоге.`;
    this.notFound.classList.remove('hidden');
  }

  renderRule(rule) {
    const d = rule.docs;
    this.notFound.classList.add('hidden');
    this.content.classList.remove('hidden');
    this.content.innerHTML = [
      this.headerCard(rule),
      this.card('Что проверяем', this.paragraphs(d.what)),
      this.card('Примеры', d.examples.map(ex => this.exampleGroup(ex)).join('')),
      this.card('Зачем нужна эта проверка', this.paragraphs(d.why)),
      this.card('Условия срабатывания', this.list(d.conditions) + this.keyFormats(d.key_formats)),
      this.card('Когда не срабатывает', this.list(d.except)),
      this.card('Роль LLM', this.paragraphs([d.llm_role])),
      d.overlap ? this.card('Пересечение с существующими инструментами', this.paragraphs([d.overlap])) : '',
      this.card('Рекомендация', this.paragraphs([d.recommendation]), 'rule-recommendation-card')
    ].join('');
  }

  headerCard(rule) {
    const severity = Dom.escapeHtml(rule.default_severity);
    const isLlm = rule.check_type === 'llm';
    const pills = [
      `Этап ${rule.stage}`,
      ...rule.platforms.map(p => RuleDetailPage.PLATFORMS[p] ?? p),
      ...rule.cwe
    ].map(text => `<span class="rule-pill">${Dom.escapeHtml(text)}</span>`).join('');
    const availability = isLlm
      ? 'В MVP не выполняется: для него нужна языковая модель.'
      : 'Правило можно выключить в настройках проверки.';

    return `
      <section class="rule-card rule-main-card">
        <div class="rule-tags">
          <span class="rule-severity rule-severity-${severity.toLowerCase()}">${severity}</span>
          <span class="rule-category">${Dom.escapeHtml(RuleDetailPage.CATEGORIES[rule.category] ?? rule.category)}</span>
          <span class="rule-pill ${isLlm ? 'rule-pill-llm' : 'rule-pill-static'}">${isLlm ? 'LLM · После MVP' : 'Статическая проверка'}</span>
          ${pills}
        </div>
        <h1 class="rule-title"><span class="rule-title-id">${Dom.escapeHtml(rule.id)}</span> ${Dom.escapeHtml(rule.title)}</h1>
        <div class="rule-description">${Dom.escapeHtml(`${rule.severity_note} ${availability}`)}</div>
      </section>
    `;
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
    return items.filter(Boolean).map(text => `<p>${this.inline(text)}</p>`).join('');
  }

  list(items) {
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
