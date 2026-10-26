// Page Object: «Замечание» — код, объяснение, исправление, переход к соседним замечаниям
class DetailPage extends BasePage {
  constructor(router) {
    super('view-detail');
    this.router = router;

    this.issues = [];
    this.currentIndex = 0;

    this.title = this.$('detail-title');
    this.filePath = this.$('detail-file-path');
    this.whatWrong = this.$('detail-what-wrong');
    this.howFix = this.$('detail-how-fix');
    this.ruleLink = this.$('detail-rule-link');
    this.codeSnippet = this.$('detail-code-snippet');
    this.diffViewer = this.$('detail-diff-viewer');
    this.badges = this.$('detail-badges');
    this.prevBtn = this.$('prev-issue-btn');
    this.nextBtn = this.$('next-issue-btn');

    this.bindEvents();
  }

  bindEvents() {
    this.prevBtn?.addEventListener('click', () => {
      if (this.currentIndex > 0) this.showIssue(this.currentIndex - 1);
    });
    this.nextBtn?.addEventListener('click', () => {
      if (this.currentIndex < this.issues.length - 1) this.showIssue(this.currentIndex + 1);
    });

    this.$('detail-back-to-report')?.addEventListener('click', () => this.router.show('report'));

    this.$('copy-path-btn')?.addEventListener('click', () => {
      navigator.clipboard.writeText(this.filePath.textContent);
      alert('Путь скопирован в буфер обмена!');
    });

    this.$('copy-patch-btn')?.addEventListener('click', () => {
      alert('Патч скопирован в буфер обмена!');
    });
  }

  // Открыть замечание index из списка issues
  open(issues, index) {
    this.issues = issues;
    this.showIssue(index);
  }

  showIssue(index) {
    if (index < 0 || index >= this.issues.length) return;

    this.currentIndex = index;
    const issue = this.issues[index];

    this.router.show('detail');

    this.title.textContent = `${issue.rule} ${issue.ruleTitle}`;
    this.filePath.textContent = `${issue.file} строка ${issue.line}`;
    this.whatWrong.textContent = issue.message;
    this.howFix.textContent = issue.howFix;
    if (this.ruleLink) this.ruleLink.textContent = `Подробнее о правиле ${issue.rule}`;

    this.renderCode(issue);
    this.renderDiff(issue);
    this.renderBadges(issue);

    if (this.prevBtn) this.prevBtn.disabled = (index === 0);
    if (this.nextBtn) this.nextBtn.disabled = (index === this.issues.length - 1);
  }

  renderCode(issue) {
    if (!this.codeSnippet || !issue.lines) return;
    this.codeSnippet.innerHTML = issue.lines.map(l =>
      `<span class="line ${l.isError ? 'error-line' : ''}"><span class="line-num">${l.num}</span> ${Dom.escapeHtml(l.text)}</span>`
    ).join('\n');
  }

  renderDiff(issue) {
    if (!this.diffViewer) return;
    let diffHtml = '';
    (issue.diffRemoved || []).forEach(rem => {
      diffHtml += `<div class="diff-line removed">-   ${Dom.escapeHtml(rem)}</div>`;
    });
    (issue.diffAdded || []).forEach(add => {
      diffHtml += `<div class="diff-line added">+   ${Dom.escapeHtml(add)}</div>`;
    });
    this.diffViewer.innerHTML = diffHtml;
  }

  renderBadges(issue) {
    if (!this.badges) return;
    const badgeClass = `badge-${issue.severity.toLowerCase()}`;
    this.badges.innerHTML = `
      <span class="badge ${badgeClass}">${issue.severity}</span>
      <span class="badge badge-category">${issue.category}</span>
      ${issue.llmVerified ? `<span class="badge badge-llm">Подтверждено LLM · уверенность ${issue.llmConfidence}%</span>` : ''}
    `;
  }
}
