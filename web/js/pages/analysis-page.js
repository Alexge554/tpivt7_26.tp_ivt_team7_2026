// Page Object: «Анализ» (#/analyses/:id, пока статус queued или running) — панель «Идёт анализ».
// Вёрстка — макет «02 Анализ» без шкалы шагов и полосы прогресса; поведение — «Описание страниц», раздел 2.
// Страница сама опрашивает GET /analyses/{id} раз в 3 секунды; при completed app.js показывает отчёт.
// Ошибка сети при опросе не останавливает страницу: показываем сообщение и повторяем запрос.
class AnalysisPage extends BasePage {
  static POLL_MS = 3000;
  static STAGES = { ingest: 'Получение кода', parse: 'Разбор', rules: 'Правила', report: 'Отчёт' };

  constructor(router) {
    super('view-analysis');
    this.router = router;

    // Задаются в app.js
    this.onBack = () => router.show('newCheck');
    this.onComplete = () => {};
    this.onNotFound = () => {};
    this.onRestart = () => {};

    this.analysis = null;
    this.timer = null;
    this.openId = 0;

    this.subtitle = this.$('analysis-subtitle');
    this.spinner = this.$('analysis-spinner');
    this.statusTitle = this.$('analysis-status-title');
    this.stage = this.$('analysis-stage');
    this.stageTitle = this.$('current-stage-title');
    this.filesCount = this.$('progress-files-count');
    this.notice = this.$('analysis-notice');
    this.cancelBtn = this.$('cancel-analysis-btn');
    this.newCheckBtn = this.$('analysis-new-check-btn');
    this.restartBtn = this.$('analysis-restart-btn');
    this.dialog = this.$('cancel-analysis-dialog');
    this.defaultNotice = this.notice?.textContent ?? '';
    this.message = null;

    this.bindEvents();
  }

  bindEvents() {
    this.$('cancel-to-new-check')?.addEventListener('click', (e) => {
      e.preventDefault();
      this.onBack();
    });
    this.newCheckBtn?.addEventListener('click', () => this.onBack());
    this.restartBtn?.addEventListener('click', () => this.restart());

    // «Отменить анализ» → подтверждение «Отменить анализ? Результаты не сохранятся»
    this.cancelBtn?.addEventListener('click', () => this.dialog?.showModal());
    this.$('cancel-analysis-dismiss')?.addEventListener('click', () => this.dialog.close());
    this.$('cancel-analysis-confirm')?.addEventListener('click', () => this.cancel());
  }

  // analysis — ответ GET /analyses/{id} со статусом queued или running
  async open(analysis) {
    this.stop();
    const openId = ++this.openId;
    this.analysis = analysis;
    this.message = null;
    this.subtitle.textContent = '';
    this.render(analysis);
    this.schedule(openId);

    const [project, ruleTypes] = await Promise.all([
      analysis.project ?? Api.getProject(analysis.project_id),
      analysis.settings ? Api.getRuleTypes() : null
    ]);
    if (openId !== this.openId) return;
    this.renderSubtitle(analysis, project, ruleTypes);
  }

  hide() {
    super.hide();
    this.stop();
    if (this.dialog?.open) this.dialog.close();
  }

  stop() {
    clearTimeout(this.timer);
    this.timer = null;
  }

  schedule(openId) {
    if (!['queued', 'running'].includes(this.analysis?.status)) return;
    this.timer = setTimeout(() => this.poll(openId), AnalysisPage.POLL_MS);
  }

  async poll(openId) {
    let analysis;
    try {
      analysis = await Api.getAnalysis(this.analysis.id);
    } catch (e) {
      if (openId !== this.openId) return;
      this.showMessage(e.status === 401
        ? 'Сессия истекла. Войдите снова, чтобы увидеть результат проверки.'
        : 'Не удалось обновить статус. Повторим через несколько секунд.');
      if (e.status !== 401) this.schedule(openId);
      return;
    }
    if (openId !== this.openId) return;
    this.message = null;
    this.apply(analysis, openId);
  }

  apply(analysis, openId) {
    if (!analysis) {
      this.onNotFound();
      return;
    }
    this.analysis = analysis;
    if (analysis.status === 'completed') {
      this.stop();
      this.onComplete(analysis);
      return;
    }
    this.render(analysis);
    this.schedule(openId);
  }

  async cancel() {
    const openId = this.openId;
    this.cancelBtn.disabled = true;
    try {
      const analysis = await Api.cancelAnalysis(this.analysis.id);
      if (openId !== this.openId) return;
      this.stop();
      this.dialog.close();
      this.message = null;
      this.apply(analysis, openId);
    } catch (e) {
      if (openId !== this.openId) return;
      this.dialog.close();
      this.showMessage(e.message || 'Не удалось отменить анализ. Попробуйте ещё раз.');
    } finally {
      this.cancelBtn.disabled = false;
    }
  }

  // «Запустить снова» — тот же проект, Pull Request и правила
  async restart() {
    const a = this.analysis;
    const openId = this.openId;
    this.restartBtn.disabled = true;
    try {
      await this.onRestart({
        project_id: a.project_id,
        pull_request_number: a.pull_request?.number,
        settings: await Api.restartSettings(a)
      });
    } catch (e) {
      // Например, 422 no_supported_files, 409 app_not_installed или 404 pull_request_not_found
      if (openId === this.openId) this.showMessage(e.message || 'Не удалось запустить проверку снова.');
    } finally {
      this.restartBtn.disabled = false;
    }
  }

  // Сообщение под статусом: ошибка опроса, отмены или повторного запуска
  showMessage(text) {
    this.message = text;
    this.notice.textContent = text;
    this.notice.classList.remove('hidden');
  }

  // «Проект shop-backend · PR #128 · статические проверки, 21 правило · запущен 05.10.2026 14:30»
  renderSubtitle(analysis, project, ruleTypes) {
    const llm = analysis.settings?.llm?.enabled || analysis.check_types?.includes('llm');
    let checks = llm ? 'статические проверки и LLM' : 'статические проверки';
    // При открытии по прямой ссылке в другой вкладке снимка настроек запуска может не быть.
    if (ruleTypes && Object.keys(ruleTypes).length) {
      const rules = analysis.settings.rules ?? {};
      const count = Object.entries(ruleTypes).filter(([id, type]) =>
        (type === 'static' || (llm && type === 'llm')) && rules[id]?.enabled !== false
      ).length;
      checks += `, ${count} ${Format.plural(count, 'правило', 'правила', 'правил')}`;
    }

    const parts = [];
    if (project) parts.push(`Проект ${project.name}`);
    if (analysis.pull_request?.number) parts.push(`PR #${analysis.pull_request.number}`);
    parts.push(checks);
    if (analysis.created_at) parts.push(`запущен ${Format.dateTime(analysis.created_at)}`);
    this.subtitle.textContent = parts.join(' · ');
  }

  render(analysis) {
    const status = analysis.status;
    const active = status === 'queued' || status === 'running';

    this.spinner.classList.toggle('hidden', !active);
    this.cancelBtn.classList.toggle('hidden', !active);
    // Под статусом: сообщение об ошибке, причина сбоя анализа или подсказка «Страница обновляется сама»
    const reason = status === 'failed' ? analysis.error?.message : null;
    this.notice.textContent = this.message ?? reason ?? this.defaultNotice;
    this.notice.classList.toggle('hidden', !active && !this.message && !reason);
    this.stage.classList.toggle('hidden', !active);
    this.newCheckBtn.classList.toggle('hidden', status !== 'cancelled');
    this.restartBtn.classList.toggle('hidden', status !== 'failed');

    if (status === 'cancelled') {
      this.statusTitle.textContent = 'Отменён';
      return;
    }
    if (status === 'failed') {
      this.statusTitle.textContent = reason ? 'Анализ не выполнен' : 'Анализ не выполнен. Попробуйте запустить снова';
      return;
    }

    this.statusTitle.textContent = 'Идёт анализ';
    const progress = analysis.progress;
    if (status === 'queued' || !progress) {
      this.stageTitle.textContent = 'В очереди';
      this.filesCount.textContent = '';
      return;
    }
    this.stageTitle.textContent = `Этап «${AnalysisPage.STAGES[progress.stage] ?? progress.stage}»`;
    this.filesCount.textContent = progress.files_total
      ? `Обработано ${progress.files_done} из ${progress.files_total} ${Format.plural(progress.files_total, 'файла', 'файлов', 'файлов')}`
      : '';
  }
}
