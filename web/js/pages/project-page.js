// Page Object: «Страница проекта» (#/projects/:id/settings) — название, репозиторий и раздел
// «Подавленные замечания» (#117): правило, файл, фрагмент, комментарий, автор, дата, «Вернуть».
// Данные: GET /projects/{id}/suppressions, DELETE /suppressions/{id} (core/docs/api.md).
class ProjectPage extends BasePage {
  constructor() {
    super('view-project');
    this.projectId = null;
    this.items = [];
    this.loadId = 0;
    this.ruleTitles = {};

    this.title = this.$('project-title');
    this.repo = this.$('project-repo');
    this.newCheckLink = this.$('project-new-check');
    this.notFound = this.$('project-not-found');
    this.content = this.$('project-content');
    this.ruleFilter = this.$('suppressions-rule');
    this.fileFilter = this.$('suppressions-file');
    this.count = this.$('suppressions-count');
    this.loading = this.$('suppressions-loading');
    this.error = this.$('suppressions-error');
    this.empty = this.$('suppressions-empty');
    this.filterEmpty = this.$('suppressions-filter-empty');
    this.table = this.$('suppressions-table');
    this.tableBody = this.$('suppressions-body');
    this.status = this.$('suppressions-status');

    this.bindEvents();
  }

  bindEvents() {
    this.ruleFilter?.addEventListener('change', () => this.renderList());
    this.fileFilter?.addEventListener('input', () => this.renderList());
    this.$('suppressions-retry')?.addEventListener('click', () => this.loadSuppressions());
    this.tableBody?.addEventListener('click', (e) => {
      const button = e.target.closest('button[data-return]');
      if (button) this.returnSuppression(button.dataset.return);
    });
  }

  async open(projectId) {
    const loadId = ++this.loadId;
    this.projectId = projectId;
    this.items = [];
    this.setStatus('');
    this.fileFilter.value = '';
    this.ruleFilter.value = 'all';
    this.notFound.classList.add('hidden');
    this.content.classList.remove('hidden');
    this.title.textContent = 'Проект';
    this.repo.innerHTML = '';
    this.newCheckLink.href = `${window.location.pathname}?project=${encodeURIComponent(projectId)}`;

    const project = await Api.getProject(projectId);
    if (loadId !== this.loadId) return;
    if (project) {
      this.title.textContent = project.name;
      const repoUrl = Dom.safeUrl(`https://github.com/${project.repo_full_name}`);
      this.repo.innerHTML = project.repo_full_name
        ? `Репозиторий <a href="${Dom.escapeHtml(repoUrl)}" target="_blank" rel="noopener">${Dom.escapeHtml(project.repo_full_name)}</a>`
        : '';
    }
    await this.loadSuppressions();
  }

  showNotFound() {
    this.content.classList.add('hidden');
    this.notFound.classList.remove('hidden');
    this.title.textContent = 'Проект не найден';
    this.repo.innerHTML = '';
  }

  async loadSuppressions() {
    const loadId = ++this.loadId;
    this.setState('loading');
    let data;
    try {
      data = await Api.getSuppressions(this.projectId);
    } catch (error) {
      if (loadId === this.loadId) this.setState('error');
      return;
    }
    if (loadId !== this.loadId) return;
    if (!data) {
      this.showNotFound();
      return;
    }
    this.items = Array.isArray(data.items) ? data.items : [];
    this.renderRuleOptions();
    this.renderList();
  }

  // loading | error | list
  setState(state) {
    this.loading.classList.toggle('hidden', state !== 'loading');
    this.error.classList.toggle('hidden', state !== 'error');
    if (state !== 'list') {
      this.empty.classList.add('hidden');
      this.filterEmpty.classList.add('hidden');
      this.table.classList.add('hidden');
      this.count.textContent = '';
    }
  }

  renderRuleOptions() {
    const current = this.ruleFilter.value;
    const ids = [...new Set(this.items.map(item => item.rule_id))].sort();
    this.ruleFilter.innerHTML = '<option value="all">Все правила</option>'
      + ids.map(id => `<option value="${Dom.escapeHtml(id)}">${Dom.escapeHtml(id)}</option>`).join('');
    this.ruleFilter.value = ids.includes(current) ? current : 'all';
  }

  filtered() {
    const rule = this.ruleFilter.value;
    const file = this.fileFilter.value.trim().toLowerCase();
    return this.items.filter(item =>
      (rule === 'all' || item.rule_id === rule) && (!file || (item.file ?? '').toLowerCase().includes(file)));
  }

  renderList() {
    this.setState('list');
    const list = this.filtered();
    const none = this.items.length === 0;
    this.empty.classList.toggle('hidden', !none);
    this.filterEmpty.classList.toggle('hidden', none || list.length > 0);
    this.table.classList.toggle('hidden', list.length === 0);
    this.count.textContent = none ? '' : `Показано ${list.length} из ${this.items.length}`;
    this.tableBody.innerHTML = list.map(item => this.rowTemplate(item)).join('');
  }

  rowTemplate(item) {
    const author = item.created_by?.login ?? 'пользователь удалён';
    const source = item.source?.analysis_id
      ? `<a href="${ReportRoute.href(item.source.analysis_id)}">${item.source.pr_number ? `PR #${Dom.escapeHtml(item.source.pr_number)}` : 'исходный анализ'}</a>`
      : '';
    return `
      <tr data-id="${Dom.escapeHtml(item.id)}">
        <td>
          <a class="suppression-rule" href="${RuleRoute.href(item.rule_id)}">${Dom.escapeHtml(item.rule_id)}</a>
          <div class="suppression-rule-title">${Dom.escapeHtml(item.rule_title ?? '')}</div>
        </td>
        <td>
          <div class="suppression-file">${Dom.escapeHtml(item.file)}</div>
          ${item.snippet ? `<code class="suppression-snippet">${Dom.escapeHtml(item.snippet)}</code>` : ''}
        </td>
        <td class="suppression-comment">${item.comment ? Dom.escapeHtml(item.comment) : '<span class="muted-text">—</span>'}</td>
        <td class="suppression-meta">
          <div>${Dom.escapeHtml(author)}</div>
          <div class="muted-text">${Dom.escapeHtml(Format.dateTime(item.created_at))}${source ? ` · ${source}` : ''}</div>
        </td>
        <td class="suppression-action"><button type="button" class="secondary-btn small" data-return="${Dom.escapeHtml(item.id)}">Вернуть</button></td>
      </tr>`;
  }

  async returnSuppression(id) {
    const confirmed = await Dialog.open({
      title: 'Вернуть подавление?',
      text: 'Замечание снова будет показываться в новых проверках проекта',
      confirmLabel: 'Вернуть'
    });
    if (!confirmed) return;
    const button = [...this.tableBody.querySelectorAll('button[data-return]')].find(b => b.dataset.return === id);
    if (button) button.disabled = true;
    this.setStatus('Возвращаем…');
    try {
      await Api.removeSuppression(id);
      this.items = this.items.filter(item => item.id !== id);
      this.renderRuleOptions();
      this.renderList();
      this.setStatus('Подавление возвращено');
    } catch (error) {
      if (error.status === 404) {
        // Подавление уже вернули в другой вкладке
        this.items = this.items.filter(item => item.id !== id);
        this.renderList();
        this.setStatus('Подавление возвращено');
        return;
      }
      if (button) button.disabled = false;
      this.setStatus('Не удалось вернуть подавление. Попробуйте ещё раз', true);
    }
  }

  setStatus(text, isError = false) {
    this.status.textContent = text;
    this.status.classList.toggle('suppressions-status-error', isError);
  }
}
