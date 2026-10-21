// Page Object: «Анализ» — шаги и прогресс проверки
class AnalysisPage extends BasePage {
  constructor(router) {
    super('view-analysis');
    this.router = router;

    // Вызывается, когда анализ дошёл до 100% (задаётся в app.js)
    this.onComplete = () => {};

    this.progressFill = this.$('progress-fill');
    this.stageTitle = this.$('current-stage-title');
    this.filesCount = this.$('progress-files-count');
    this.stepRules = this.$('step-rules');
    this.stepLlm = this.$('step-llm');
    this.stepReport = this.$('step-report');

    this.$('cancel-to-new-check')?.addEventListener('click', () => this.router.show('newCheck'));
    this.$('cancel-analysis-btn')?.addEventListener('click', () => this.router.show('newCheck'));
  }

  // Имитация анализа до подключения бэкенда
  start() {
    let progress = 10;
    this.progressFill.style.width = '10%';

    const timer = setInterval(() => {
      progress += 20;
      this.progressFill.style.width = `${progress}%`;

      if (progress === 50) {
        this.stageTitle.textContent = 'Этап «Проверка LLM»';
        this.filesCount.textContent = 'Обработка ответов модели...';
        this.stepRules?.classList.add('completed');
        this.stepLlm?.classList.add('active');
      }

      if (progress >= 100) {
        clearInterval(timer);
        this.stepLlm?.classList.add('completed');
        this.stepReport?.classList.add('completed');
        this.onComplete();
      }
    }, 600);
  }
}
