// Page Object: «Каталог правил» — список правил со ссылками «Подробнее» на страницу правила
class RulesCatalogPage extends BasePage {
  constructor() {
    super('view-rules-catalog');
    this.list = this.$('catalog-rules-list');
  }

  async load() {
    const { items } = await Api.getRules();
    this.list.innerHTML = items.map(rule => this.rowTemplate(rule)).join('');
  }

  rowTemplate(rule) {
    const severity = Dom.escapeHtml(rule.default_severity);
    const llmBadge = rule.check_type === 'llm'
      ? '<span class="badge badge-llm">LLM · После MVP</span>'
      : '';
    return `
      <div class="catalog-rule-row">
        <div class="catalog-rule-main">
          <span class="badge badge-${severity.toLowerCase()}">${severity}</span>
          <strong><span class="catalog-rule-code">${Dom.escapeHtml(rule.id)}</span>${Dom.escapeHtml(rule.title)}</strong>
          ${llmBadge}
        </div>
        <a class="text-btn view-rule-btn" href="${RuleRoute.href(rule.id)}" data-rule="${Dom.escapeHtml(rule.id)}">Подробнее</a>
      </div>
    `;
  }
}
