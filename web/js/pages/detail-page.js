// Боковая панель замечания (отчёт остаётся виден слева, как на макете)
class DetailPage {
  constructor() {
    this.issues = [];
    this.currentIndex = 0;
    this.loadId = 0;
    this.onRuleLink = () => {};

    this.overlay = document.getElementById('sidebar-overlay');
    this.panel = document.getElementById('issue-sidebar');
    this.counter = document.getElementById('sidebar-counter');
    this.title = document.getElementById('sidebar-title');
    this.filePath = document.getElementById('sidebar-file-path');
    this.whatWrong = document.getElementById('sidebar-what-wrong');
    this.howFix = document.getElementById('sidebar-how-fix');
    this.ruleLink = document.getElementById('sidebar-rule-link');
    this.codeSnippet = document.getElementById('sidebar-code');
    this.badges = document.getElementById('sidebar-badges');
    this.prevBtn = document.getElementById('sidebar-prev');
    this.nextBtn = document.getElementById('sidebar-next');
    this.closeBtn = document.getElementById('sidebar-close');
    this.copyBtn = document.getElementById('sidebar-copy-path');

    this.bindEvents();
  }

  bindEvents() {
    this.prevBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      if (this.currentIndex > 0) this.showIssue(this.currentIndex - 1);
    });
    this.nextBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      if (this.currentIndex < this.issues.length - 1) this.showIssue(this.currentIndex + 1);
    });
    this.closeBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.close();
    });
    this.panel?.addEventListener('click', (e) => e.stopPropagation());
    this.overlay?.addEventListener('click', (e) => {
      if (e.target === this.overlay) this.close();
    });
    document.addEventListener('keydown', (e) => {
      if (this.isOpen() && e.key === 'Escape') this.close();
    });
    this.copyBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      navigator.clipboard.writeText(this.filePath?.textContent || '');
    });
    this.ruleLink?.addEventListener('click', (e) => {
      e.preventDefault();
      e.stopPropagation();
      this.close();
      this.onRuleLink();
    });
  }

  isOpen() {
    return this.overlay?.classList.contains('is-open');
  }

  open(issues, index, loadIssue) {
    if (!this.overlay || !issues?.length) return;
    this.issues = issues;
    this.loadIssue = loadIssue;
    const safeIndex = Math.max(0, Math.min(index, issues.length - 1));
    this.showIssue(safeIndex);
  }

  close() {
    this.loadId++;
    this.overlay?.classList.remove('is-open');
    this.overlay?.setAttribute('aria-hidden', 'true');
    document.body.classList.remove('issue-sidebar-open');
    document.querySelectorAll('.issue-row').forEach(row => row.classList.remove('selected'));
  }

  async showIssue(index) {
    if (!this.overlay || index < 0 || index >= this.issues.length) return;

    this.currentIndex = index;
    const issue = this.issues[index];

    document.body.classList.add('issue-sidebar-open');
    this.overlay.classList.add('is-open');
    this.overlay.setAttribute('aria-hidden', 'false');

    if (this.counter) this.counter.textContent = `Замечание ${index + 1} из ${this.issues.length}`;
    this.renderIssue(issue);
    this.updateNavButtons();
    document.querySelectorAll('.issue-row').forEach(row => {
      row.classList.toggle('selected', row.dataset.id === String(issue.id));
    });

    if (!this.loadIssue || !this.codeSnippet) return;
    const loadId = ++this.loadId;
    this.codeSnippet.textContent = 'Загружаем фрагмент кода…';
    try {
      const details = await this.loadIssue(issue.id);
      if (loadId !== this.loadId) return;
      if (details) {
        this.issues[index] = details;
        this.renderIssue(details);
      } else {
        this.codeSnippet.textContent = 'Замечание не найдено или удалено.';
      }
    } catch (error) {
      if (loadId !== this.loadId) return;
      this.codeSnippet.textContent = error.status === 401
        ? 'Войдите через GitHub, чтобы открыть замечание.'
        : 'Не удалось загрузить замечание. Откройте его ещё раз.';
    }
  }

  renderIssue(issue) {
    if (this.title) this.title.textContent = `${issue.rule} ${issue.ruleTitle}`;
    if (this.filePath) this.filePath.textContent = `${issue.file} строка ${issue.line}`;
    if (this.whatWrong) this.whatWrong.textContent = issue.message;
    if (this.howFix) this.howFix.textContent = issue.howFix;
    if (this.ruleLink) this.ruleLink.textContent = `Подробнее о правиле ${issue.rule}`;
    this.renderCode(issue);
    this.renderBadges(issue);
  }

  updateNavButtons() {
    if (this.prevBtn) this.prevBtn.disabled = this.currentIndex <= 0;
    if (this.nextBtn) this.nextBtn.disabled = this.currentIndex >= this.issues.length - 1;
  }

  renderCode(issue) {
    if (!this.codeSnippet) return;
    if (!issue.lines?.length) {
      this.codeSnippet.textContent = ['Фрагмент кода недоступен.', issue.snippet].filter(Boolean).join('\n');
      return;
    }
    this.codeSnippet.innerHTML = issue.lines.map(l =>
      `<span class="line ${l.isError ? 'error-line' : ''}"><span class="line-num">${Dom.escapeHtml(l.num)}</span> ${Dom.escapeHtml(l.text)}</span>`
    ).join('\n');
  }

  renderBadges(issue) {
    if (!this.badges) return;
    const severity = Dom.escapeHtml(issue.severity);
    const category = Dom.escapeHtml(issue.category);
    const badgeClass = `badge-${severity.toLowerCase()}`;
    this.badges.innerHTML = `
      <span class="badge ${badgeClass}">${severity}</span>
      <span class="badge badge-category">${category}</span>
      <span class="badge badge-tech-green">Статическая проверка</span>
    `;
  }
}
