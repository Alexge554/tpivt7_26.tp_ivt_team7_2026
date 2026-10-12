// Page Object: «Отчёт» — плашка пропущенных правил, фильтры, таблица замечаний
class ReportPage extends BasePage {
  constructor(router, detailPage) {
    super('view-report');
    this.router = router;
    this.detailPage = detailPage;

    this.allIssues = [];

    this.warningBanner = this.$('report-warning-banner');
    this.tableBody = this.$('report-table-body');
    this.countLabel = this.$('showing-count-label');
    this.filterSeverity = this.$('filter-severity');
    this.filterLlmOnly = this.$('filter-llm-only');
    this.filterPath = this.$('filter-path-input');

    this.bindEvents();
  }

  bindEvents() {
    this.filterSeverity?.addEventListener('change', () => this.applyFilters());
    this.filterLlmOnly?.addEventListener('change', () => this.applyFilters());
    this.filterPath?.addEventListener('input', () => this.applyFilters());
    this.$('reset-filters-btn')?.addEventListener('click', () => this.resetFilters());

    this.$('export-json-btn')?.addEventListener('click', () => {
      Api.downloadFile('report.json', JSON.stringify(this.allIssues, null, 2));
    });

    this.$('report-back-btn')?.addEventListener('click', () => this.router.show('newCheck'));
  }

  // --- Загрузка ---
  async load(disabledRuleCodes) {
    this.allIssues = await Api.getReportIssues();
    this.renderWarning(disabledRuleCodes);
    this.renderTable(this.allIssues);
  }

  renderWarning(disabledCodes) {
    if (!this.warningBanner) return;
    if (disabledCodes.length > 0) {
      this.warningBanner.textContent = `⚠️ Не проверялись: ${disabledCodes.join(', ')} — отключено в настройках проекта.`;
      this.warningBanner.classList.remove('hidden');
    } else {
      this.warningBanner.classList.add('hidden');
    }
  }

  // --- Таблица ---
  renderTable(issues) {
    if (!this.tableBody) return;

    this.tableBody.innerHTML = '';
    this.countLabel.textContent = `Показано ${issues.length} из ${this.allIssues.length} замечаний`;

    issues.forEach((issue) => {
      const tr = document.createElement('tr');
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
        <td>${issue.message}</td>
        <td>${issue.llmVerified ? `<span class="badge badge-llm">LLM ${issue.llmConfidence}%</span>` : '—'}</td>
      `;

      tr.addEventListener('click', () => this.openIssue(issue));
      this.tableBody.appendChild(tr);
    });
  }

  openIssue(issue) {
    const index = this.allIssues.findIndex(i => i.id === issue.id);
    this.detailPage.open(this.allIssues, index !== -1 ? index : 0);
  }

  // --- Фильтры ---
  applyFilters() {
    const sev = this.filterSeverity.value;
    const llmOnly = this.filterLlmOnly.checked;
    const query = this.filterPath.value.toLowerCase();

    const filtered = this.allIssues.filter(i => {
      if (sev !== 'all' && i.severity !== sev) return false;
      if (llmOnly && !i.llmVerified) return false;
      if (query && !i.file.toLowerCase().includes(query)) return false;
      return true;
    });

    this.renderTable(filtered);
  }

  resetFilters() {
    this.filterSeverity.value = 'all';
    this.filterLlmOnly.checked = false;
    this.filterPath.value = '';
    this.renderTable(this.allIssues);
  }
}
