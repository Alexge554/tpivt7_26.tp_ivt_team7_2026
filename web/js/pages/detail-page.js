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
    this.copyStatus = document.getElementById('sidebar-copy-status');
    this.copyStatusTimer = null;
    this.fixBox = document.getElementById('sidebar-fix');
    this.fixHint = document.getElementById('sidebar-fix-hint');
    this.fixConsent = document.getElementById('sidebar-fix-consent');
    this.fixConsentCheck = document.getElementById('sidebar-fix-consent-check');
    this.fixBtn = document.getElementById('sidebar-fix-btn');
    this.fixStatus = document.getElementById('sidebar-fix-status');
    this.fixDiff = document.getElementById('sidebar-fix-diff');
    // Задаётся отчётом: может ли замечание получить исправление и запрос исправления
    this.fixOptions = () => null;
    this.requestFix = null;
    // Блок «Оценка замечания» (#116): кнопки видит только владелец анализа (задаёт отчёт)
    this.feedbackBox = document.getElementById('sidebar-feedback');
    this.feedbackComment = document.getElementById('sidebar-feedback-comment');
    this.falsePositiveBtn = document.getElementById('false-positive-btn');
    this.markFixedBtn = document.getElementById('mark-fixed-btn');
    this.clearFeedbackBtn = document.getElementById('feedback-clear-btn');
    this.feedbackStatus = document.getElementById('sidebar-feedback-status');
    this.feedbackPending = false;
    this.canMark = () => false;
    this.saveFeedback = null;
    this.onFeedbackChange = () => {};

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
      this.copyPath();
    });
    this.fixBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.fix();
    });
    this.falsePositiveBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.markFalsePositive();
    });
    this.markFixedBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.changeFeedback('fixed', null);
    });
    this.clearFeedbackBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.changeFeedback(null, null);
    });
    this.ruleLink?.addEventListener('click', (e) => {
      e.preventDefault();
      e.stopPropagation();
      this.close();
      this.onRuleLink();
    });
  }

  // Копирование пути: Clipboard API, а при отказе браузера — запасной execCommand.
  // Раньше вызов был без await/catch и при отказе копирование молча не срабатывало.
  async copyPath() {
    const text = (this.filePath?.textContent || '').trim();
    if (!text) {
      this.showCopyStatus('Путь не найден', true);
      return;
    }

    try {
      if (typeof navigator.clipboard?.writeText !== 'function') {
        throw new Error('Clipboard API недоступен');
      }
      await navigator.clipboard.writeText(text);
      this.showCopyStatus('Скопировано');
    } catch (error) {
      try {
        this.copyPathFallback(text);
        this.showCopyStatus('Скопировано');
      } catch (fallbackError) {
        this.showCopyStatus('Не удалось скопировать', true);
      }
    }
  }

  // Запасной способ для несекьюрного контекста и браузеров без Clipboard API
  copyPathFallback(text) {
    const area = document.createElement('textarea');
    area.value = text;
    area.setAttribute('readonly', '');
    area.style.position = 'fixed';
    area.style.top = '-1000px';
    area.style.opacity = '0';
    document.body.appendChild(area);
    area.select();
    area.setSelectionRange(0, text.length);

    let copied = false;
    try {
      copied = document.execCommand('copy');
    } finally {
      document.body.removeChild(area);
    }
    if (!copied) throw new Error('execCommand copy failed');
  }

  showCopyStatus(message, isError = false) {
    if (!this.copyStatus) return;
    clearTimeout(this.copyStatusTimer);
    this.copyStatus.textContent = message;
    this.copyStatus.classList.toggle('copy-status--error', isError);
    this.copyStatusTimer = setTimeout(() => {
      this.copyStatus.textContent = '';
      this.copyStatus.classList.remove('copy-status--error');
    }, 2000);
  }

  clearCopyStatus() {
    if (!this.copyStatus) return;
    clearTimeout(this.copyStatusTimer);
    this.copyStatus.textContent = '';
    this.copyStatus.classList.remove('copy-status--error');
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
    this.clearCopyStatus();
    if (this.title) this.title.textContent = `${issue.rule} ${issue.ruleTitle}`;
    if (this.filePath) this.filePath.textContent = `${issue.file} строка ${issue.line}`;
    if (this.whatWrong) this.whatWrong.textContent = issue.message;
    if (this.howFix) this.howFix.textContent = issue.howFix;
    if (this.ruleLink) this.ruleLink.textContent = `Подробнее о правиле ${issue.rule}`;
    this.renderCode(issue);
    this.renderBadges(issue);
    this.renderFix(issue);
    this.renderFeedback(issue);
  }

  // ---------- «Оценка замечания» ----------
  // Нет отметки: «Ложное срабатывание» и «Исправлено». Есть отметка: кнопка другой отметки и «Снять отметку».
  renderFeedback(issue) {
    if (!this.feedbackBox) return;
    const allowed = this.canMark(issue);
    this.feedbackBox.classList.toggle('hidden', !allowed);
    if (!allowed) return;
    if (this.feedbackId !== issue.id) {
      this.feedbackId = issue.id;
      this.feedbackPending = false;
      this.setFeedbackStatus('');
    }
    const type = issue.feedback?.type ?? null;
    this.falsePositiveBtn.classList.toggle('hidden', type === 'false_positive');
    this.markFixedBtn.classList.toggle('hidden', type === 'fixed');
    this.clearFeedbackBtn.classList.toggle('hidden', !type);
    [this.falsePositiveBtn, this.markFixedBtn, this.clearFeedbackBtn].forEach(btn => { btn.disabled = this.feedbackPending; });

    const comment = issue.feedback?.comment;
    this.feedbackComment.textContent = comment ? `Комментарий: ${comment}` : '';
    this.feedbackComment.classList.toggle('hidden', !comment);
  }

  async markFalsePositive() {
    const comment = await Dialog.open({
      title: 'Почему это ложное срабатывание?',
      confirmLabel: 'Отметить',
      field: { label: 'Комментарий поможет команде улучшить правило. Необязательно', maxLength: 500 }
    });
    if (comment === null) return;
    await this.changeFeedback('false_positive', comment);
  }

  // type = null — снять отметку
  async changeFeedback(type, comment) {
    const issue = this.issues[this.currentIndex];
    if (!issue || !this.saveFeedback || this.feedbackPending) return;
    const id = issue.id;
    this.feedbackPending = true;
    this.setFeedbackStatus('Сохраняем…');
    this.renderFeedback(issue);
    try {
      const feedback = await this.saveFeedback(id, type, comment);
      this.issues.filter(item => item.id === id).forEach(item => { item.feedback = feedback; });
      this.onFeedbackChange(id, feedback);
      if (this.feedbackId === id) this.setFeedbackStatus(type ? 'Отметка сохранена' : 'Отметка снята');
    } catch (error) {
      if (this.feedbackId === id) {
        const message = error.status === 422 && error.message ? error.message : 'Не удалось сохранить отметку. Попробуйте ещё раз';
        this.setFeedbackStatus(message, true);
      }
    } finally {
      if (this.feedbackId === id) {
        this.feedbackPending = false;
        const current = this.issues[this.currentIndex];
        if (current?.id === id) {
          this.renderBadges(current);
          this.renderFeedback(current);
        }
      }
    }
  }

  setFeedbackStatus(text, isError = false) {
    if (!this.feedbackStatus) return;
    this.feedbackStatus.textContent = text;
    this.feedbackStatus.classList.toggle('sidebar-feedback-error', isError);
  }

  static FIX_STATUS = {
    verified: 'Правило больше не срабатывает. Проверьте, что патч не меняет логику.',
    not_fixed: 'Не устраняет проблему: правило срабатывает снова.',
    apply_failed: 'Патч не применился к коду.'
  };

  // Блок «Исправление»: показывается, если LLM настроена и правило можно проверить повторно
  renderFix(issue) {
    if (!this.fixBox) return;
    const options = this.fixOptions(issue);
    this.fixBox.classList.toggle('hidden', !options);
    if (!options) return;
    if (this.fixId === issue.id && this.fixPending) return;
    this.fixId = issue.id;
    this.fixPending = false;
    this.fixBtn.disabled = false;
    this.fixBtn.textContent = 'Предложить исправление';
    this.fixConsent.classList.toggle('hidden', !options.consentRequired);
    this.fixConsentCheck.checked = false;
    this.fixStatus.classList.add('hidden');
    this.fixDiff.classList.add('hidden');
    if (issue.suggestedFix) this.showFix({ status: 'verified', diff: issue.suggestedFix, message: '' });
  }

  async fix() {
    const issue = this.issues[this.currentIndex];
    const options = issue && this.fixOptions(issue);
    if (!options || !this.requestFix) return;
    const consent = options.consentRequired && this.fixConsentCheck.checked;
    if (options.consentRequired && !consent) {
      this.showFixMessage('Отметьте согласие: фрагмент кода будет отправлен облачной модели.', true);
      return;
    }
    const id = issue.id;
    this.fixPending = true;
    this.fixBtn.disabled = true;
    this.fixBtn.textContent = 'Готовим исправление…';
    this.fixDiff.classList.add('hidden');
    this.showFixMessage('LLM готовит патч, затем правило запускается повторно. Это может занять до минуты.', false);
    try {
      const result = await this.requestFix(id, consent);
      if (this.fixId !== id) return;
      if (result.status === 'verified') issue.suggestedFix = result.diff;
      this.showFix(result);
    } catch (error) {
      if (this.fixId !== id) return;
      if (error.code === 'consent_required') this.fixConsent.classList.remove('hidden');
      this.showFixMessage(error.message || 'Не удалось получить исправление. Попробуйте ещё раз.', true);
    } finally {
      if (this.fixId === id) {
        this.fixPending = false;
        this.fixBtn.disabled = false;
        this.fixBtn.textContent = 'Предложить исправление ещё раз';
      }
    }
  }

  showFix(result) {
    const title = DetailPage.FIX_STATUS[result.status] ?? result.status;
    const details = result.message && result.status !== 'verified' ? ` ${result.message}` : '';
    this.showFixMessage(title + details, result.status !== 'verified');
    this.fixStatus.classList.toggle('sidebar-fix-ok', result.status === 'verified');
    if (!result.diff) {
      this.fixDiff.classList.add('hidden');
      return;
    }
    this.fixDiff.innerHTML = result.diff.split('\n').map(line => {
      const kind = line.startsWith('@@') ? 'hunk' : line.startsWith('+') && !line.startsWith('+++') ? 'add'
        : line.startsWith('-') && !line.startsWith('---') ? 'del' : 'ctx';
      return `<span class="diff-${kind}">${Dom.escapeHtml(line)}</span>`;
    }).join('\n');
    this.fixDiff.classList.remove('hidden');
  }

  showFixMessage(text, warning) {
    this.fixStatus.textContent = text;
    this.fixStatus.classList.toggle('sidebar-fix-warning', warning);
    this.fixStatus.classList.remove('sidebar-fix-ok', 'hidden');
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
      ${FeedbackLabels.html(issue, 'feedback-label')}
    `;
  }
}
