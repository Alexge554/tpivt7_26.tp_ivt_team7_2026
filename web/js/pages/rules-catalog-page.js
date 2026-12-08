// Page Object: «Каталог правил» — поиск, фильтры, состояния загрузки/ошибки и список по категориям.
// Вёрстка и состояния — по макету «06 Каталог правил» и листу состояний.
class RulesCatalogPage extends BasePage {
  static PLATFORMS = {
    java: 'Java',
    ts_backend: 'TS-бэкенд',
    react: 'React',
    angular: 'Angular'
  };

  static CATEGORIES = [
    ['Security', 'Безопасность'],
    ['Reliability', 'Надёжность'],
    ['Performance', 'Производительность'],
    ['Maintainability', 'Сопровождаемость']
  ];

  // Короткие пояснения к бейджу серьёзности в таблице
  static SEVERITY_NOTES = {
    'SEC-001': 'MEDIUM для токенов',
    'SEC-002': 'до CRITICAL',
    'SEC-005': 'MEDIUM не для паролей',
    'SEC-006': 'до CRITICAL',
    'SEC-010': 'LOW для *'
  };

  constructor() {
    super('view-rules-catalog');
    this.filtersCard = this.$('catalog-filters-card');
    this.tableCard = this.$('catalog-table-card');
    this.tbody = this.$('catalog-rules-body');
    this.tableFooter = this.$('catalog-table-footer');
    this.count = this.$('catalog-count');
    this.resetBtn = this.$('catalog-reset');
    this.errorBox = this.$('catalog-error');
    this.emptyBox = this.$('catalog-empty');
    this.emptyText = this.$('catalog-empty-text');
    this.emptyResetBtn = this.$('catalog-empty-reset');
    this.searchInput = this.$('catalog-search');
    this.searchClearBtn = this.$('catalog-search-clear');
    this.categorySelect = this.$('catalog-category');
    this.typeSelect = this.$('catalog-type');
    this.statusSelect = this.$('catalog-status');
    this.platformSelect = this.$('catalog-platform');
    this.staticCount = this.$('catalog-static-count');
    this.llmCount = this.$('catalog-llm-count');
    this.readyCount = this.$('catalog-ready-count');

    this.rules = null;
    this.total = 0;
    this.loaded = false;

    this.bindEvents();
  }

  bindEvents() {
    this.searchInput?.addEventListener('input', () => this.render());
    this.searchInput?.addEventListener('keydown', (event) => {
      if (event.key === 'Escape' && this.searchInput.value) {
        this.searchInput.value = '';
        this.render();
      }
    });
    this.searchClearBtn?.addEventListener('click', () => {
      this.searchInput.value = '';
      this.render();
      this.searchInput.focus();
    });
    [this.categorySelect, this.typeSelect, this.statusSelect, this.platformSelect].forEach(select => {
      select?.addEventListener('change', () => this.render());
    });
    this.resetBtn?.addEventListener('click', () => this.resetFilters());
    this.emptyResetBtn?.addEventListener('click', () => this.resetFilters());
    this.$('catalog-retry')?.addEventListener('click', () => this.load(true));

    // Строка целиком кликабельна; ссылку в названии не перехватываем
    this.tbody?.addEventListener('click', (event) => {
      if (event.target.closest('a')) return;
      const row = event.target.closest('tr[data-rule]');
      if (row) window.location.hash = RuleRoute.href(row.dataset.rule);
    });
  }

  // force = true — повторная загрузка по кнопке «Повторить»
  async load(force = false) {
    if (this.loaded && !force) {
      this.render();
      return;
    }

    this.loaded = false;
    this.rules = null;
    this.showLoading();
    try {
      // Демонстрация состояний без бэкенда: ?rules-state=loading или ?rules-state=error
      const previewState = new URLSearchParams(window.location.search).get('rules-state');
      if (previewState === 'loading') return;
      if (previewState === 'error') {
        this.showError();
        return;
      }

      const { items } = await Api.getRules();
      this.rules = Array.isArray(items) ? items : [];
      this.total = this.rules.length;
      this.buildCategoryOptions();
      this.loaded = true;
      this.render();
    } catch (error) {
      this.loaded = false;
      this.showError();
    }
  }

  resetFilters() {
    this.searchInput.value = '';
    this.categorySelect.value = 'all';
    this.typeSelect.value = 'all';
    if (this.statusSelect) this.statusSelect.value = 'all';
    this.platformSelect.value = 'all';
    this.render();
    this.searchInput.focus();
  }

  isFiltered() {
    return Boolean(
      this.searchInput.value.trim()
      || this.categorySelect.value !== 'all'
      || this.typeSelect.value !== 'all'
      || (this.statusSelect && this.statusSelect.value !== 'all')
      || this.platformSelect.value !== 'all'
    );
  }

  buildCategoryOptions() {
    const present = new Set(this.rules.map(rule => rule.category));
    const current = this.categorySelect.value;
    const options = RulesCatalogPage.CATEGORIES
      .filter(([key]) => present.has(key))
      .map(([key, label]) => `<option value="${Dom.escapeHtml(key)}">${Dom.escapeHtml(label)}</option>`);

    this.categorySelect.innerHTML = `<option value="all">Все категории</option>${options.join('')}`;
    this.categorySelect.value = current !== 'all' && present.has(current) ? current : 'all';
  }

  filteredRules() {
    const query = this.searchInput.value.trim().toLowerCase();
    const category = this.categorySelect.value;
    const type = this.typeSelect.value;
    const status = this.statusSelect?.value ?? 'all';
    const platform = this.platformSelect.value;

    return this.rules.filter(rule => {
      if (query) {
        const inId = rule.id.toLowerCase().includes(query);
        const inTitle = rule.title.toLowerCase().includes(query);
        if (!inId && !inTitle) return false;
      }
      if (category !== 'all' && rule.category !== category) return false;
      if (type !== 'all' && rule.check_type !== type) return false;
      if (status !== 'all' && RuleStatus.of(rule)?.key !== status) return false;
      if (platform !== 'all' && !rule.platforms.includes(platform)) return false;
      return true;
    });
  }

  render() {
    if (!this.rules) return;

    this.filtersCard.classList.remove('hidden');
    this.errorBox.classList.add('hidden');

    const query = this.searchInput.value.trim();
    const filtered = this.filteredRules();

    this.staticCount.textContent = String(this.rules.filter(rule => rule.check_type !== 'llm').length);
    this.llmCount.textContent = String(this.rules.filter(rule => rule.check_type === 'llm').length);
    if (this.readyCount) this.readyCount.textContent = String(this.rules.filter(rule => RuleStatus.of(rule)?.key === 'ready').length);

    this.searchClearBtn.classList.toggle('hidden', !query);
    this.resetBtn.classList.toggle('hidden', !this.isFiltered());
    this.count.classList.remove('hidden');
    this.count.textContent = `Показано ${filtered.length} из ${this.total} ${this.pluralGenitive(this.total)}`;

    if (filtered.length === 0) {
      this.tableCard.classList.add('hidden');
      this.tableFooter.classList.add('hidden');
      this.emptyBox.classList.remove('hidden');
      this.emptyResetBtn.classList.toggle('hidden', !this.isFiltered());
      this.emptyText.textContent = this.emptyMessage(query);
      return;
    }

    this.emptyBox.classList.add('hidden');
    this.tableCard.classList.remove('hidden');
    this.tableFooter.classList.add('hidden');
    this.tbody.innerHTML = this.groups(filtered)
      .map(group => this.groupTemplate(group) + group.items.map(rule => this.rowTemplate(rule, query)).join(''))
      .join('');
  }

  showLoading() {
    this.filtersCard.classList.remove('hidden');
    this.errorBox.classList.add('hidden');
    this.emptyBox.classList.add('hidden');
    this.tableCard.classList.remove('hidden');
    this.tableFooter.classList.remove('hidden');
    this.count.classList.add('hidden');
    this.resetBtn.classList.add('hidden');
    this.searchClearBtn.classList.add('hidden');
    this.tableFooter.textContent = 'Загружаем правила…';
    this.tbody.innerHTML = Array.from({ length: 5 }, (_, index) => this.skeletonRow(index)).join('');
  }

  showError() {
    this.filtersCard.classList.add('hidden');
    this.tableCard.classList.add('hidden');
    this.emptyBox.classList.add('hidden');
    this.count.classList.add('hidden');
    this.errorBox.classList.remove('hidden');
  }

  groups(rules) {
    const byCategory = new Map();
    rules.forEach(rule => {
      if (!byCategory.has(rule.category)) byCategory.set(rule.category, []);
      byCategory.get(rule.category).push(rule);
    });

    const known = RulesCatalogPage.CATEGORIES.map(([key]) => key);
    const ordered = [
      ...known.filter(key => byCategory.has(key)),
      ...[...byCategory.keys()].filter(key => !known.includes(key))
    ];

    return ordered.map(key => ({
      key,
      title: RulesCatalogPage.CATEGORIES.find(([category]) => category === key)?.[1] ?? key,
      items: byCategory.get(key).slice().sort((a, b) => a.id.localeCompare(b.id))
    }));
  }

  groupTemplate(group) {
    return `
      <tr class="catalog-group-row">
        <th colspan="6" scope="rowgroup">
          <span class="catalog-group-name">${Dom.escapeHtml(group.title)}</span>
          <span class="catalog-group-count">${group.items.length} ${this.plural(group.items.length, 'правило')}</span>
        </th>
      </tr>
    `;
  }

  rowTemplate(rule, query) {
    const severity = Dom.escapeHtml(String(rule.default_severity ?? '').toUpperCase());
    const isLlm = rule.check_type === 'llm';
    const note = RulesCatalogPage.SEVERITY_NOTES[rule.id];
    const platforms = rule.platforms
      .map(platform => `<span class="catalog-platform">${Dom.escapeHtml(RulesCatalogPage.PLATFORMS[platform] ?? platform)}</span>`)
      .join('');

    return `
      <tr class="catalog-row${query ? ' catalog-row--match' : ''}" data-rule="${Dom.escapeHtml(rule.id)}">
        <td class="catalog-id">${Dom.escapeHtml(rule.id)}</td>
        <td class="catalog-name"><a href="${RuleRoute.href(rule.id)}">${this.highlight(rule.title, query)}</a></td>
        <td><span class="catalog-type catalog-type--${isLlm ? 'llm' : 'static'}">${isLlm ? 'LLM' : 'Код'}</span></td>
        <td>${RuleStatus.badge(rule)}</td>
        <td><div class="catalog-platforms">${platforms}</div></td>
        <td>
          <div class="catalog-severity-cell">
            <span class="catalog-severity catalog-severity--${severity.toLowerCase()}">${severity}</span>
            ${note ? `<span class="catalog-note">${Dom.escapeHtml(note)}</span>` : ''}
          </div>
        </td>
      </tr>
    `;
  }

  highlight(title, query) {
    if (!query) return Dom.escapeHtml(title);
    const index = title.toLowerCase().indexOf(query.toLowerCase());
    if (index < 0 || (query && !title)) return Dom.escapeHtml(title);
    const before = title.slice(0, index);
    const match = title.slice(index, index + query.length);
    const after = title.slice(index + query.length);
    return `${Dom.escapeHtml(before)}<mark>${Dom.escapeHtml(match)}</mark>${Dom.escapeHtml(after)}`;
  }

  skeletonRow(index) {
    const titleWidth = index % 2 === 0 ? 'catalog-skeleton--title' : 'catalog-skeleton--title-wide';
    return `
      <tr class="catalog-skeleton-row" aria-hidden="true">
        <td><span class="catalog-skeleton catalog-skeleton--id"></span></td>
        <td><span class="catalog-skeleton ${titleWidth}"></span></td>
        <td><span class="catalog-skeleton catalog-skeleton--type"></span></td>
        <td><span class="catalog-skeleton catalog-skeleton--type"></span></td>
        <td><span class="catalog-skeleton catalog-skeleton--platforms"></span></td>
        <td><span class="catalog-skeleton catalog-skeleton--severity"></span></td>
      </tr>
    `;
  }

  emptyMessage(query) {
    if (query) {
      return `По запросу «${query}» с выбранными фильтрами ничего нет. Проверьте ID или название правила либо сбросьте фильтры.`;
    }
    if (this.isFiltered()) {
      return 'С выбранными фильтрами ничего нет. Измените фильтры или сбросьте их.';
    }
    return 'В каталоге пока нет правил.';
  }

  plural(count, one) {
    const forms = one === 'правило'
      ? ['правило', 'правила', 'правил']
      : [one, one, one];
    const mod10 = count % 10;
    const mod100 = count % 100;
    if (mod10 === 1 && mod100 !== 11) return forms[0];
    if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return forms[1];
    return forms[2];
  }

  // «Показано N из 24 правил»: после «из» — родительный падеж
  pluralGenitive(count) {
    const mod10 = count % 10;
    const mod100 = count % 100;
    if (mod10 === 1 && mod100 !== 11) return 'правила';
    return 'правил';
  }
}
