// Page Object: «Анализ» — шаги и прогресс проверки
class AnalysisPage extends BasePage {
  constructor(router) {
    super('view-analysis');
    this.router = router;
    this.onComplete = () => {};

    this.progressFill = this.$('progress-fill');
    this.stageTitle = this.$('current-stage-title');
    this.filesCount = this.$('progress-files-count');
    this.stepRules = this.$('step-rules');
    this.stepReport = this.$('step-report');

    this.$('cancel-to-new-check')?.addEventListener('click', () => this.router.show('newCheck'));
    this.$('cancel-analysis-btn')?.addEventListener('click', () => this.router.show('newCheck'));
  }

  start() {
    let progress = 10;
    this.progressFill.style.width = '10%';
    this.stageTitle.textContent = 'Этап «Правила»';
    this.filesCount.textContent = 'Обработано 87 из 120 файлов';
    this.stepRules?.classList.add('active');
    this.stepRules?.classList.remove('completed');
    this.stepReport?.classList.remove('completed', 'active');

    const timer = setInterval(() => {
      progress += 30;
      this.progressFill.style.width = `${Math.min(progress, 100)}%`;

      if (progress >= 100) {
        clearInterval(timer);
        this.stepRules?.classList.add('completed');
        this.stepRules?.classList.remove('active');
        this.stepReport?.classList.add('completed');
        this.onComplete();
      }
    }, 700);
  }
}
