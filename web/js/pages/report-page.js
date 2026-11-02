// Page Object: «Отчёт» — плашка пропущенных правил, фильтры, таблица замечаний
const SEVERITY_RANK = { CRITICAL: 1, HIGH: 2, MEDIUM: 3, LOW: 4, INFO: 5 };

class ReportPage extends BasePage {
  constructor(router, detailPage) {
    super('view-report');
    this.router = router;
    this.detailPage = detailPage;
    this.allIssues = [];
    this.visibleIssues = [];
    this.sortBy = 'severity';
    this.sortDir = 'asc';

    this.warningBanner = this.$('report-warning-banner');
    this.tableBody = this.$('report-table-body');
    this.countLabel = this.$('showing-count-label');
    this.filterSeverity = this.$('filter-severity');
    this.filterCategory = this.$('filter-category');
    this.filterRule = this.$('filter-rule');
    this.filterPath = this.$('filter-path-input');
    this.filterSort = this.$('filter-sort');
    this.filterSuppressed = this.$('filter-suppressed');
    this.tableHead = this.root?.querySelector('.report-table thead');

    this.bindEvents();
  }

  bindEvents() {
    this.filterSeverity?.addEventListener('change', () => this.applyFilters());
    this.filterCategory?.addEventListener('change', () => this.applyFilters());
    this.filterRule?.addEventListener('change', () => this.applyFilters());
    this.filterPath?.addEventListener('input', () => this.applyFilters());
    this.filterSuppressed?.addEventListener('change', () => this.applyFilters());
    this.filterSort?.addEventListener('change', () => {
      this.sortBy = this.filterSort.value || 'severity';
      this.applyFilters();
    });

    this.tableBody?.addEventListener('click', (e) => {
      const row = e.target.closest('tr.issue-row');
      if (!row) return;
      const issueId = Number(row.dataset.id);
      const issue = this.visibleIssues.find(i => i.id === issueId);
      if (issue) this.openIssue(issue);
    });

    this.tableHead?.addEventListener('click', (e) => {
      const th = e.target.closest('th[data-sort]');
      if (!th) return;
      const key = th.dataset.sort;
      if (this.sortBy === key) {
        this.sortDir = this.sortDir === 'asc' ? 'desc' : 'asc';
      } else {
        this.sortBy = key;
        this.sortDir = key === 'severity' ? 'asc' : 'asc';
      }
      if (this.filterSort) {
        const hasOption = [...this.filterSort.options].some(o => o.value === key);
        if (hasOption) this.filterSort.value = key;
      }
      this.applyFilters();
    });

    this.$('reset-filters-btn')?.addEventListener('click', () => this.resetFilters());

    this.$('export-json-btn')?.addEventListener('click', () => {
      Api.downloadFile('report.json', JSON.stringify(this.allIssues, null, 2));
    });

    this.$('report-back-btn')?.addEventListener('click', () => this.router.show('newCheck'));
  }

  async load(disabledRuleCodes) {
    this.allIssues = await Api.getReportIssues();
    this.fillRuleFilter();
    this.renderWarning(disabledRuleCodes);
    this.applyFilters();
  }

  fillRuleFilter() {
    if (!this.filterRule) return;
    const rules = [...new Set(this.allIssues.map(i => i.rule))];
    this.filterRule.innerHTML = '<option value="all">Все</option>' +
      rules.map(rule => `<option value="${rule}">${rule}</option>`).join('');
  }

  renderWarning(disabledCodes) {
    if (!this.warningBanner) return;
    const disabled = disabledCodes.length ? `${disabledCodes.join(', ')} — отключено в настройках проверки` : '';
    const parts = [disabled, 'SEC-003, REL-002 — проверки с LLM, в MVP не выполняются.'].filter(Boolean);
    this.warningBanner.innerHTML = `Не проверялись: ${parts.join('; ')}`;
    this.warningBanner.classList.remove('hidden');
  }

  sortIssues(issues) {
    const dir = this.sortDir === 'asc' ? 1 : -1;
    const list = [...issues];

    list.sort((a, b) => {
      let cmp = 0;
      switch (this.sortBy) {
        case 'severity':
          cmp = (SEVERITY_RANK[a.severity] || 99) - (SEVERITY_RANK[b.severity] || 99);
          break;
        case 'rule':
          cmp = a.rule.localeCompare(b.rule, 'ru');
          break;
        case 'file':
          cmp = `${a.file}:${a.line}`.localeCompare(`${b.file}:${b.line}`, 'ru');
          break;
        case 'message':
          cmp = (a.message || '').localeCompare(b.message || '', 'ru');
          break;
        default:
          cmp = 0;
      }
      return cmp * dir;
    });

    return list;
  }

  updateSortHeaders() {
    if (!this.tableHead) return;
    this.tableHead.querySelectorAll('th[data-sort]').forEach(th => {
      const active = th.dataset.sort === this.sortBy;
      th.classList.toggle('sort-active', active);
      th.setAttribute('aria-sort', active ? (this.sortDir === 'asc' ? 'ascending' : 'descending') : 'none');
    });
  }

  renderTable(issues) {
    if (!this.tableBody) return;

    this.visibleIssues = issues;
    this.tableBody.innerHTML = '';
    this.countLabel.textContent = `Показано ${issues.length} из ${this.allIssues.length} замечаний`;
    this.updateSortHeaders();

    issues.forEach((issue) => {
      const tr = document.createElement('tr');
      tr.className = 'issue-row';
      tr.dataset.id = String(issue.id);
      const badgeClass = `badge-${issue.severity.toLowerCase()}`;

      tr.innerHTML = `
        <td><span class="badge ${badgeClass}">${issue.severity}</span></td>
        <td>
          <strong>${issue.rule}</strong><br>
          <small style="color:var(--text-muted);">${issue.ruleTitle}</small>
        </td>
        <td style="font-family:var(--font-code); font-size:0.8rem;">
          .../${issue.file.split('/').pop()}:${issue.line}
        </td>
        <td>
          <div class="issue-message-cell">
            <span>${issue.message}</span>
            <button type="button" class="text-btn open-issue-btn">Открыть ›</button>
          </div>
        </td>
      `;

      this.tableBody.appendChild(tr);
    });
  }

  openIssue(issue) {
    const list = this.visibleIssues.length ? this.visibleIssues : this.allIssues;
    const index = list.findIndex(i => i.id === issue.id);
    this.detailPage.open(list, index !== -1 ? index : 0);
  }

  applyFilters() {
    const sev = this.filterSeverity?.value || 'all';
    const category = this.filterCategory?.value || 'all';
    const rule = this.filterRule?.value || 'all';
    const query = (this.filterPath?.value || '').toLowerCase();
    const showSuppressed = this.filterSuppressed?.checked;

    const filtered = this.allIssues.filter(i => {
      if (!showSuppressed && i.suppressed) return false;
      if (sev !== 'all' && i.severity !== sev) return false;
      if (category !== 'all' && i.category !== category) return false;
      if (rule !== 'all' && i.rule !== rule) return false;
      if (query && !i.file.toLowerCase().includes(query)) return false;
      return true;
    });

    this.renderTable(this.sortIssues(filtered));
  }

  resetFilters() {
    if (this.filterSeverity) this.filterSeverity.value = 'all';
    if (this.filterCategory) this.filterCategory.value = 'all';
    if (this.filterRule) this.filterRule.value = 'all';
    if (this.filterPath) this.filterPath.value = '';
    if (this.filterSuppressed) this.filterSuppressed.checked = false;
    if (this.filterSort) this.filterSort.value = 'severity';
    this.sortBy = 'severity';
    this.sortDir = 'asc';
    this.applyFilters();
  }
}
