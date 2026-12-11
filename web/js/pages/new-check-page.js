// Page Object: «Новая проверка» — проект, загрузка файлов, правила, LLM, запуск
class NewCheckPage extends BasePage {
  constructor(authStore, authModal) {
    super('view-new-check');
    this.auth = authStore;
    this.authModal = authModal;

    // Вызывается при запуске проверки авторизованным пользователем (задаётся в app.js)
    this.onStartCheck = () => {};
    this.onProjectsChange = () => {};

    this.selectedFiles = [];

    // Элементы страницы
    this.guestBanner = this.$('guest-banner');
    this.bannerLoginLink = this.$('banner-login-link');
    this.projectSelectCard = this.$('project-select-card');
    this.projectSelect = this.$('project-select');
    this.projectHint = this.$('project-hint');
    this.projectRetryBtn = this.$('project-retry-btn');
    this.newProjectForm = this.$('new-project-form');
    this.newProjectName = this.$('new-project-name');
    this.newProjectRepo = this.$('new-project-repo');
    this.repoHint = this.$('repo-hint');
    this.repoRetryBtn = this.$('repo-retry-btn');
    this.githubInstallLink = this.$('github-install-link');
    this.newProjectAlert = this.$('new-project-alert');
    this.createProjectBtn = this.$('create-project-btn');
    this.prFieldGroup = this.$('pr-field-group');
    this.prSelect = this.$('pr-select');
    this.prHint = this.$('pr-hint');
    this.prRetryBtn = this.$('pr-retry-btn');
    this.prAlert = this.$('pr-alert');

    // Блок «Файлы Pull Request» (GET /projects/{id}/pull-requests/{number}/files)
    this.prFilesPlaceholder = this.$('pr-files-placeholder');
    this.prFilesLoading = this.$('pr-files-loading');
    this.prFilesError = this.$('pr-files-error');
    this.prFilesErrorTitle = this.$('pr-files-error-title');
    this.prFilesErrorText = this.$('pr-files-error-text');
    this.prFilesRetryBtn = this.$('pr-files-retry-btn');
    this.prFilesContent = this.$('pr-files-content');
    this.prFilesTitle = this.$('pr-files-title');
    this.prFilesMeta = this.$('pr-files-meta');
    this.prFilesNothing = this.$('pr-files-nothing');
    this.prFilesSummary = this.$('pr-files-summary');
    this.prFilesSkipped = this.$('pr-files-skipped');
    this.prFilesList = this.$('pr-files-list');
    this.prFilesMore = this.$('pr-files-more');
    this.prFilesMoreBtn = this.$('pr-files-more-btn');
    this.dropzone = this.$('dropzone');
    this.fileInput = this.$('file-input');
    this.browseFilesBtn = this.$('browse-files-btn');
    this.fileListContainer = this.$('file-list-container');
    this.fileList = this.$('file-list');
    this.fileCountLabel = this.$('file-count-label');
    this.totalRulesBadge = this.$('total-rules-badge');
    this.categoriesList = this.$('categories-list');
    // check_type по коду правила из каталога: в ответе check-settings его нет
    this.ruleTypes = {};
    this.settingsLoading = this.$('settings-loading');
    this.settingsError = this.$('settings-error');
    this.settingsRetryBtn = this.$('settings-retry-btn');
    this.settingsNoneSelected = this.$('settings-none-selected');
    this.settingsRecommendation = this.$('settings-recommendation');
    this.settingsSaved = this.$('settings-saved');
    this.settingsSaveError = this.$('settings-save-error');
    this.settingsSaveErrorText = this.$('settings-save-error-text');
    this.settingsSaveRetryBtn = this.$('settings-save-retry-btn');
    this.saveSettingsBtn = this.$('save-settings-btn');
    this.settingsProjectHint = this.$('settings-project-hint');
    this.staticCheckMeta = this.$('static-check-meta');
    this.settingsFooterButtons = this.root.querySelectorAll('#what-to-check-card .card-footer-buttons button');
    this.llmEnableCheck = this.$('llm-enable-check');
    this.llmConsentCheck = this.$('llm-consent-check');
    this.llmConsentBox = this.$('llm-consent-box');
    this.llmBlock = this.$('llm-block');
    this.llmConsentText = this.$('llm-consent-text');
    this.llm = { available: false, consentRequired: false };
    // Выбор LLM-правил поштучно: по умолчанию включены, пока LLM включена
    this.llmRuleSelection = {};
    this.startCheckBtn = this.$('start-check-btn');
    this.noFilesHint = this.$('no-files-hint');

    // Загрузка проектов, репозиториев и Pull Request
    this.projects = [];
    this.pullRequests = [];
    this.repositories = null;
    this.projectRequestId = 0;
    this.prRequestId = 0;
    this.repoRequestId = 0;
    this.projectCreating = false;
    this.selectedPrNumber = null;
    // Клик по «+ Новый проект» в шапке во время загрузки списка проектов
    this.pendingNewProject = false;

    // Ответ последнего запроса файлов; null — PR не выбран, идёт загрузка или ошибка
    this.prFiles = null;
    this.prFilesShown = NewCheckPage.PREVIEW_FILES;
    this.prFilesRequestId = 0;

    // Текущая загрузка настроек: ответ устаревшего запроса не должен перерисовать панель
    this.settingsRequestId = 0;
    this.wasLoggedIn = false;
    this.settingsAvailable = false;
    this.currentProjectId = null;
    this.projectSettings = null;
    this.saving = false;

    this.bindPrFilesEvents();
    this.bindProjectEvents();
    this.bindFileEvents();
    this.bindRuleEvents();
    this.bindLlmEvents();
    this.bindStartEvents();
    this.auth.subscribe(() => this.renderAuthState());
    // Настройки требуют сессии, поэтому грузим их после проверки входа, а не сразу
    this.renderAuthState();
  }

  // --- Проект и Pull Request ---
  bindProjectEvents() {
    this.projectSelect?.addEventListener('change', () => this.handleProjectChange());
    this.projectRetryBtn?.addEventListener('click', () => this.loadProjects());
    this.createProjectBtn?.addEventListener('click', () => this.createProject());
    this.newProjectName?.addEventListener('input', () => {
      this.hideNewProjectAlert();
      this.updateCreateButton();
    });
    this.newProjectRepo?.addEventListener('change', () => {
      this.hideNewProjectAlert();
      this.updateCreateButton();
    });
    this.repoRetryBtn?.addEventListener('click', () => this.loadRepositories(true));
    this.prRetryBtn?.addEventListener('click', () => {
      const projectId = this.selectedProjectId();
      if (projectId) this.loadPullRequests(projectId);
    });
    this.prSelect?.addEventListener('change', () => {
      this.handlePullRequestChange();
      this.loadPrFiles();
    });
  }

  // «+ Новый проект» в шапке: показать форму, даже если список проектов ещё грузится
  openNewProjectForm() {
    if (!this.auth.isLoggedIn) {
      this.authModal.open();
      return;
    }
    if (!this.projectSelect) return;

    // Если список ещё загружается, после ответа не выбираем первый проект
    this.pendingNewProject = this.projectSelect.disabled;

    let option = [...this.projectSelect.options].find(item => item.value === 'new');
    if (!option) {
      option = document.createElement('option');
      option.value = 'new';
      option.textContent = '+ Новый проект';
      this.projectSelect.appendChild(option);
    }

    this.projectSelect.value = 'new';
    this.handleProjectChange();
    this.newProjectName?.focus();
  }

  rememberProjectAnalysis(projectId, analysis) {
    const project = this.projects.find(item => item.id === projectId);
    if (!project || Date.parse(project.last_analysis_at) > Date.parse(analysis.created_at)) return;

    project.last_analysis_id = analysis.id;
    project.last_analysis_at = analysis.created_at ?? project.last_analysis_at;
    this.onProjectsChange(this.projects);
  }

  // Список своих проектов: GET /api/v1/projects
  async loadProjects(selectId = null) {
    const requestId = ++this.projectRequestId;

    this.projects = [];
    this.onProjectsChange(this.projects, 'Загружаем проекты…');
    this.projectSelect.disabled = true;
    this.projectSelect.innerHTML = '<option value="">Загрузка проектов…</option>';
    this.projectHint.textContent = 'Загружаем проекты…';
    this.projectRetryBtn.classList.add('hidden');
    this.resetPullRequestState('Сначала выберите проект');
    this.loadPrFiles();

    try {
      const { items } = await Api.getProjects();
      if (requestId !== this.projectRequestId) return;

      this.projects = Array.isArray(items) ? items : [];
      this.renderProjectOptions();
      this.onProjectsChange(this.projects);
      this.projectSelect.disabled = false;

      if (this.pendingNewProject) {
        // Пока грузились проекты, пользователь нажал «+ Новый проект» в шапке
        this.pendingNewProject = false;
        this.projectSelect.value = 'new';
        this.projectHint.textContent =
          'Проект связан с репозиторием GitHub, к которому подключён GitHub App авторевьюера.';
      } else if (this.projects.length === 0) {
        this.projectHint.textContent = 'У вас пока нет проектов. Создайте первый проект.';
        this.projectSelect.value = 'new';
      } else {
        const deepLink = new URLSearchParams(window.location.search).get('project');
        const desired = [selectId, deepLink]
          .find(value => value && this.projects.some(project => project.id === value));
        this.projectSelect.value = desired || this.projects[0].id;
        this.projectHint.textContent =
          'Проект связан с репозиторием GitHub, к которому подключён GitHub App авторевьюера.';
      }

      this.handleProjectChange();
    } catch (err) {
      if (requestId !== this.projectRequestId) return;
      console.error('Не удалось загрузить проекты:', err);
      this.onProjectsChange([], 'Не удалось загрузить проекты');
      this.projectSelect.disabled = false;
      this.projectSelect.innerHTML =
        '<option value="">Не удалось загрузить проекты</option><option value="new">+ Новый проект</option>';
      this.projectHint.textContent = this.projectListErrorMessage(err);
      this.projectRetryBtn.classList.remove('hidden');
      if (this.pendingNewProject) {
        this.pendingNewProject = false;
        this.projectSelect.value = 'new';
        this.handleProjectChange();
      } else {
        // Без проекта показываем значения по умолчанию из каталога правил
        this.loadSettings();
        this.loadPrFiles();
      }
    }
  }

  renderProjectOptions() {
    const options = ['<option value="">Выберите проект</option>'];
    this.projects.forEach(project => {
      options.push(
        `<option value="${Dom.escapeHtml(project.id)}">` +
        `${Dom.escapeHtml(project.name)} — ${Dom.escapeHtml(project.repo_full_name)}</option>`
      );
    });
    options.push('<option value="new">+ Новый проект</option>');
    this.projectSelect.innerHTML = options.join('');
  }

  // Реакция на выбор проекта: форма нового проекта, список PR и настройки
  handleProjectChange() {
    const value = this.projectSelect?.value ?? '';
    const isNewProject = value === 'new';
    this.projectRetryBtn?.classList.add('hidden');
    this.newProjectForm?.classList.toggle('hidden', !isNewProject);
    if (!isNewProject) this.repoRequestId++;

    if (isNewProject) {
      this.resetPullRequestState('Сначала создайте проект');
      this.prHint.textContent = 'Список появится после создания проекта.';
      this.loadRepositories();
      this.loadSettings();
      this.loadPrFiles();
      return;
    }

    const projectId = this.selectedProjectId();
    if (!projectId) {
      this.resetPullRequestState('Сначала выберите проект');
      this.prHint.textContent = 'Список появится после выбора проекта.';
      this.loadSettings();
      this.loadPrFiles();
      return;
    }

    this.pullRequests = [];
    this.selectedPrNumber = null;
    this.loadPrFiles();
    this.loadPullRequests(projectId);
    this.loadSettings();
  }

  // Список открытых/draft PR выбранного проекта: GET /projects/{id}/pull-requests
  async loadPullRequests(projectId) {
    const requestId = ++this.prRequestId;

    this.pullRequests = [];
    this.selectedPrNumber = null;
    this.prSelect.disabled = true;
    this.prSelect.innerHTML = '<option value="">Загрузка Pull Request…</option>';
    this.prHint.textContent = 'Загружаем открытые Pull Request…';
    this.prAlert.classList.add('hidden');
    this.prRetryBtn.classList.add('hidden');
    this.loadPrFiles();

    try {
      const { items } = await Api.getPullRequests(projectId);
      if (requestId !== this.prRequestId) return;

      this.pullRequests = Array.isArray(items) ? items : [];
      if (this.pullRequests.length === 0) {
        this.prSelect.innerHTML = '<option value="">Нет открытых Pull Request</option>';
        this.prHint.textContent = 'В репозитории нет открытых или draft Pull Request.';
        return;
      }

      this.renderPullRequestOptions();
      this.prSelect.disabled = false;
      this.prSelect.value = String(this.pullRequests[0].number);
      this.handlePullRequestChange();
      this.loadPrFiles();
    } catch (err) {
      if (requestId !== this.prRequestId) return;
      console.error('Не удалось загрузить Pull Request:', err);
      this.prSelect.innerHTML = '<option value="">Не удалось загрузить Pull Request</option>';
      this.prHint.textContent = 'Список Pull Request недоступен.';
      this.showPullRequestError(
        this.pullRequestErrorMessage(err),
        err?.status !== 401
      );
    }
  }

  renderPullRequestOptions() {
    const options = ['<option value="">Выберите Pull Request</option>'];
    this.pullRequests.forEach(pr => {
      const author = pr.author || 'ghost';
      const draft = pr.state === 'draft' ? ' · draft' : '';
      options.push(
        `<option value="${Dom.escapeHtml(pr.number)}">#${Dom.escapeHtml(pr.number)} ${Dom.escapeHtml(pr.title)}${draft}` +
        ` · ${Dom.escapeHtml(pr.head_ref)} → ${Dom.escapeHtml(pr.base_ref)} · ${Dom.escapeHtml(author)}</option>`
      );
    });
    this.prSelect.innerHTML = options.join('');
  }

  handlePullRequestChange() {
    const number = Number(this.prSelect?.value);
    this.selectedPrNumber = Number.isFinite(number) && number > 0 ? number : null;

    const pr = this.pullRequests.find(item => item.number === this.selectedPrNumber);
    if (!pr) {
      this.prHint.textContent = this.pullRequests.length
        ? 'Выберите Pull Request из списка.'
        : 'Список появится после выбора проекта.';
      return;
    }

    const project = this.projects.find(project => project.id === this.selectedProjectId());
    const repo = project ? ` · ${project.repo_full_name}` : '';
    const author = pr.author || 'ghost';
    this.prHint.textContent =
      `#${pr.number} ${pr.title}${repo} · ${pr.head_ref} → ${pr.base_ref}` +
      ` · ${author} · обновлён ${Format.dateTime(pr.updated_at)}`;
  }

  selectedPullRequestNumber() {
    return this.selectedPrNumber;
  }

  resetPullRequestState(placeholder) {
    this.prRequestId++;
    this.pullRequests = [];
    this.selectedPrNumber = null;
    if (this.prSelect) {
      this.prSelect.disabled = true;
      this.prSelect.innerHTML = `<option value="">${Dom.escapeHtml(placeholder)}</option>`;
    }
    if (this.prHint) this.prHint.textContent = 'Список появится после выбора проекта.';
    this.prAlert?.classList.add('hidden');
    this.prRetryBtn?.classList.add('hidden');
  }

  showPullRequestError(message, canRetry) {
    if (this.prAlert) {
      this.prAlert.textContent = message;
      this.prAlert.classList.remove('hidden');
      this.prAlert.classList.add('error');
    }
    this.prRetryBtn?.classList.toggle('hidden', !canRetry);
  }

  // Репозитории для формы нового проекта: GET /github/repositories
  async loadRepositories(force = false) {
    if (this.repositories && !force) {
      this.hideNewProjectAlert();
      this.renderRepositories();
      return;
    }

    const requestId = ++this.repoRequestId;
    this.repositories = null;
    this.newProjectRepo.disabled = true;
    this.newProjectRepo.innerHTML = '<option value="">Загрузка репозиториев…</option>';
    this.repoHint.textContent = 'Загружаем доступные репозитории…';
    this.repoRetryBtn.classList.add('hidden');
    this.githubInstallLink.classList.add('hidden');
    this.hideNewProjectAlert();
    this.updateCreateButton();

    try {
      const data = await Api.getGithubRepositories();
      if (requestId !== this.repoRequestId) return;

      this.repositories = {
        items: Array.isArray(data?.items) ? data.items : [],
        installUrl: data?.install_url ?? null
      };
      this.renderRepositories();
    } catch (err) {
      if (requestId !== this.repoRequestId) return;
      console.error('Не удалось загрузить репозитории:', err);
      this.newProjectRepo.innerHTML = '<option value="">Не удалось загрузить репозитории</option>';
      this.repoHint.textContent = this.repositoriesErrorMessage(err);
      this.repoRetryBtn.classList.remove('hidden');
      this.updateCreateButton();
    }
  }

  renderRepositories() {
    if (!this.repositories) return;

    const { items, installUrl } = this.repositories;
    const safeInstallUrl = Dom.safeUrl(installUrl);
    if (safeInstallUrl) {
      this.githubInstallLink.href = safeInstallUrl;
      this.githubInstallLink.classList.remove('hidden');
    } else {
      this.githubInstallLink.classList.add('hidden');
    }

    if (items.length === 0) {
      this.newProjectRepo.disabled = true;
      this.newProjectRepo.innerHTML = '<option value="">Нет доступных репозиториев</option>';
      this.repoHint.textContent = 'Нет доступных репозиториев. Подключите GitHub App авторевьюера.';
      this.repoRetryBtn.classList.add('hidden');
      this.updateCreateButton();
      return;
    }

    const options = ['<option value="">Выберите репозиторий</option>'];
    items.forEach(repository => {
      const suffix = repository.private ? ' · приватный' : '';
      options.push(
        `<option value="${Dom.escapeHtml(repository.full_name)}">` +
        `${Dom.escapeHtml(repository.full_name)}${suffix}</option>`
      );
    });
    this.newProjectRepo.innerHTML = options.join('');
    this.newProjectRepo.disabled = false;
    this.repoHint.textContent = 'Только репозитории, к которым подключён GitHub App авторевьюера.';
    this.repoRetryBtn.classList.add('hidden');
    this.updateCreateButton();
  }

  updateCreateButton() {
    if (!this.createProjectBtn) return;
    const name = this.newProjectName?.value.trim() ?? '';
    const repo = this.newProjectRepo?.value ?? '';
    const canCreate = !this.projectCreating
      && Boolean(name)
      && Boolean(repo)
      && !this.newProjectRepo?.disabled;
    this.createProjectBtn.disabled = !canCreate;
    this.createProjectBtn.textContent = this.projectCreating ? 'Создание…' : 'Создать проект';
  }

  // POST /api/v1/projects с CSRF: создать проект и сразу выбрать его
  async createProject() {
    if (this.projectCreating) return;

    const name = this.newProjectName?.value.trim() ?? '';
    const repoFullName = this.newProjectRepo?.value ?? '';
    this.hideNewProjectAlert();

    if (!name) {
      this.showNewProjectAlert('Введите название проекта.');
      this.newProjectName?.focus();
      return;
    }
    if (!repoFullName) {
      this.showNewProjectAlert('Выберите репозиторий GitHub.');
      return;
    }

    this.projectCreating = true;
    this.updateCreateButton();
    try {
      const created = await Api.createProject(name, repoFullName);
      this.newProjectName.value = '';
      this.newProjectRepo.value = '';
      this.hideNewProjectAlert();
      await this.loadProjects(created?.id ?? null);
    } catch (err) {
      console.error('Не удалось создать проект:', err);
      this.showNewProjectAlert(this.createProjectErrorMessage(err));

      if (err?.code === 'app_not_installed' && this.repositories?.installUrl) {
        const safeInstallUrl = Dom.safeUrl(this.repositories.installUrl);
        if (safeInstallUrl) {
          this.githubInstallLink.href = safeInstallUrl;
          this.githubInstallLink.classList.remove('hidden');
        }
      }

      const field = Array.isArray(err?.details?.fields) ? err.details.fields[0]?.path : null;
      if (field === 'name') this.newProjectName?.focus();
      if (field === 'repo_full_name') this.newProjectRepo?.focus();
      if (err?.code === 'conflict') this.newProjectName?.focus();
    } finally {
      this.projectCreating = false;
      this.updateCreateButton();
    }
  }

  showNewProjectAlert(message) {
    if (!this.newProjectAlert) return;
    this.newProjectAlert.textContent = message;
    this.newProjectAlert.classList.remove('hidden');
    this.newProjectAlert.classList.add('error');
  }

  hideNewProjectAlert() {
    this.newProjectAlert?.classList.add('hidden');
  }

  projectListErrorMessage(err) {
    if (err?.status === 401) return 'Сессия истекла. Войдите заново.';
    return 'Не удалось загрузить проекты. Попробуйте ещё раз.';
  }

  pullRequestErrorMessage(err) {
    if (err?.code === 'app_not_installed') {
      return 'GitHub App не установлен или нет доступа к репозиторию. Подключите приложение и повторите.';
    }
    if (err?.status === 401) return 'Сессия истекла. Войдите заново.';
    if (err?.status === 404) return 'Проект не найден. Обновите список проектов.';
    if (err?.status === 502) return 'GitHub недоступен. Повторите попытку.';
    return err?.message || 'Не удалось загрузить Pull Request.';
  }

  repositoriesErrorMessage(err) {
    if (err?.status === 401) return 'Сессия истекла. Войдите заново.';
    if (err?.status === 502) return 'GitHub недоступен: не удалось получить репозитории.';
    return err?.message || 'Не удалось загрузить репозитории.';
  }

  createProjectErrorMessage(err) {
    if (err?.code === 'app_not_installed') {
      return 'GitHub App не установлен или нет доступа к репозиторию. Подключите приложение и повторите.';
    }
    if (err?.status === 502) return 'GitHub недоступен. Повторите попытку.';
    if (err?.status === 409 && err?.code === 'conflict') {
      return err.message || 'Проект с таким названием уже существует.';
    }
    if (err?.status === 422 && Array.isArray(err?.details?.fields) && err.details.fields[0]?.message) {
      return err.details.fields[0].message;
    }
    return err?.message || 'Не удалось создать проект.';
  }

  resetProjectState() {
    this.projectRequestId++;
    this.repoRequestId++;
    this.projects = [];
    this.repositories = null;
    this.projectCreating = false;

    if (this.projectSelect) {
      this.projectSelect.disabled = true;
      this.projectSelect.innerHTML = '<option value="">Выберите проект</option>';
    }
    this.projectHint.textContent = 'Загружайте проекты после входа в аккаунт.';
    this.projectRetryBtn.classList.add('hidden');

    this.newProjectForm?.classList.add('hidden');
    if (this.newProjectName) this.newProjectName.value = '';
    if (this.newProjectRepo) {
      this.newProjectRepo.disabled = true;
      this.newProjectRepo.innerHTML = '<option value="">Выберите репозиторий</option>';
    }
    this.repoHint.textContent = 'Только репозитории, к которым подключён GitHub App авторевьюера.';
    this.repoRetryBtn.classList.add('hidden');
    this.githubInstallLink.classList.add('hidden');
    this.hideNewProjectAlert();

    this.resetPullRequestState('Сначала выберите проект');
    this.prHint.textContent = 'Список появится после выбора проекта.';
    this.updateCreateButton();
    this.loadPrFiles();
  }

  // --- Файлы Pull Request: предпросмотр перед запуском (макеты «01» и «01б») ---
  bindPrFilesEvents() {
    this.prFilesRetryBtn?.addEventListener('click', () => this.loadPrFiles());
    this.prFilesMoreBtn?.addEventListener('click', () => {
      this.prFilesShown += NewCheckPage.PREVIEW_FILES;
      this.renderPrFileRows();
    });
  }

  // Проект (UUID, если есть, иначе значение демонстрационного списка) — для запроса файлов
  selectedProjectKey() {
    const value = this.projectSelect?.value;
    if (!value || value === 'new') return null;
    return this.selectedProjectId() ?? value;
  }

  // Загружает файлы выбранного PR. Ответ устаревшего запроса (сменили PR/проект/вышли) игнорируется.
  async loadPrFiles() {
    // В этой версии страницы блока файлов PR может не быть — тогда запуск
    // не должен зависеть от ответа GitHub, но проект и PR всё равно обязательны.
    if (!this.prFilesContent && !this.prFilesPlaceholder) {
      this.prFiles = null;
      this.updateLaunchState();
      return;
    }

    const requestId = ++this.prFilesRequestId;
    // ?pr_files=… — демонстрационные состояния без реального проекта/PR
    const mockState = typeof PrFilesMock !== 'undefined' && PrFilesMock.state();
    const projectKey = this.selectedProjectKey() ?? (mockState ? 'demo' : null);
    const number = this.selectedPrNumber ?? (mockState ? 128 : null);
    this.prFiles = null;
    this.prFilesShown = NewCheckPage.PREVIEW_FILES;

    if (!this.auth?.isLoggedIn || !projectKey || !number) {
      this.showPrFilesState('placeholder');
      this.updateLaunchState();
      return;
    }

    this.showPrFilesState('loading');
    this.updateLaunchState();
    try {
      const data = await Api.getPullRequestFiles(projectKey, number);
      if (requestId !== this.prFilesRequestId) return;
      if (!data || !Array.isArray(data.files)) throw new Error('Некорректный ответ сервера');
      this.prFiles = data;
      this.renderPrFiles(data);
      this.showPrFilesState('content');
    } catch (err) {
      if (requestId !== this.prFilesRequestId) return;
      console.error('Не удалось загрузить файлы Pull Request:', err);
      this.renderPrFilesError(err);
      this.showPrFilesState('error');
    } finally {
      if (requestId === this.prFilesRequestId) this.updateLaunchState();
    }
  }

  showPrFilesState(state) {
    this.prFilesPlaceholder?.classList.toggle('hidden', state !== 'placeholder');
    this.prFilesLoading?.classList.toggle('hidden', state !== 'loading');
    this.prFilesError?.classList.toggle('hidden', state !== 'error');
    this.prFilesContent?.classList.toggle('hidden', state !== 'content');
  }

  // Тексты ошибок — «11. Новая проверка: требования»; для неизвестного кода — message с бэкенда
  renderPrFilesError(err) {
    const known = {
      pull_request_not_found: ['Pull Request не найден', 'Возможно, он закрыт, слит или удалён. Выберите другой Pull Request.', false],
      app_not_installed: ['Нет доступа к репозиторию', 'GitHub App авторевьюера отключён от репозитория или у вас больше нет к нему доступа. Подключите приложение и обновите страницу.', false],
      pr_too_large: ['Pull Request слишком большой', 'В нём больше 3000 файлов. Разбейте изменения на несколько Pull Request.', false],
      github_unavailable: ['GitHub недоступен', 'Не удалось получить файлы из GitHub. Попробуйте ещё раз через минуту.', true],
      not_found: ['Проект не найден', 'Проект удалён или принадлежит другому пользователю. Выберите другой проект.', false]
    };
    const [title, text, retry] = known[err?.code]
      ?? ['Не удалось загрузить файлы', err?.message || 'Проверьте соединение и попробуйте ещё раз.', true];
    if (this.prFilesErrorTitle) this.prFilesErrorTitle.textContent = title;
    if (this.prFilesErrorText) this.prFilesErrorText.textContent = text;
    this.prFilesRetryBtn?.classList.toggle('hidden', !retry);
  }

  renderPrFiles(data) {
    const url = `https://github.com/${data.repo}/pull/${data.number}`;
    this.prFilesTitle.textContent = `#${data.number} ${data.title ?? ''}`;
    this.prFilesTitle.href = /^[\w.-]+\/[\w.-]+$/.test(data.repo ?? '') ? url : '#';

    const updated = data.updated_at ? ` · обновлён ${Format.dateTime(data.updated_at)}` : '';
    const draft = data.state === 'draft' ? ' · черновик' : '';
    this.prFilesMeta.textContent =
      `${data.repo} · ${data.head_ref} → ${data.base_ref} · автор ${data.author}${updated}${draft}`;

    const files = data.files;
    const changed = data.totals?.changed ?? files.length;
    const toCheck = data.totals?.to_check ?? files.filter(file => !file.skip_reason).length;
    this.prFilesSummary.innerHTML =
      `<strong>Изменено ${Dom.escapeHtml(changed)} ${Format.plural(changed, 'файл', 'файла', 'файлов')}</strong> · будет проверено ${Dom.escapeHtml(toCheck)}`;

    // Причины пропуска считаем по самим файлам: так текст совпадает со строками списка
    const counts = {};
    files.filter(file => file.skip_reason).forEach(file => {
      const label = NewCheckPage.SKIP_SHORT[file.skip_reason] ?? 'другое';
      counts[label] = (counts[label] ?? 0) + 1;
    });
    const skipped = Object.values(counts).reduce((sum, n) => sum + n, 0);
    this.prFilesSkipped.textContent = skipped
      ? `Пропущено ${skipped}: ${Object.entries(counts).map(([label, n]) => `${label} — ${n}`).join(', ')}`
      : '';

    this.prFilesNothing?.classList.toggle('hidden', toCheck > 0);
    this.renderPrFileRows();
  }

  // Первые prFilesShown файлов (по 50) и кнопка «Показать ещё N файлов»
  renderPrFileRows() {
    const files = this.prFiles?.files ?? [];
    const visible = files.slice(0, this.prFilesShown);
    this.prFilesList.innerHTML = visible.map(file => this.prFileRowTemplate(file)).join('');

    const rest = files.length - visible.length;
    this.prFilesMore?.classList.toggle('hidden', rest <= 0);
    if (rest > 0 && this.prFilesMoreBtn) {
      this.prFilesMoreBtn.textContent = `Показать ещё ${rest} ${Format.plural(rest, 'файл', 'файла', 'файлов')}`;
    }
  }

  prFileRowTemplate(file) {
    const path = Dom.escapeHtml(file.path ?? '');
    // «+2 103 -7»: нулевую часть не показываем, тысячи разделяем пробелом
    const num = (n) => Number(n ?? 0).toLocaleString('ru-RU');
    const lines = [file.additions ? `+${num(file.additions)}` : '', file.deletions ? `-${num(file.deletions)}` : '']
      .filter(Boolean).join(' ');
    const label = { added: 'добавлен', removed: 'удалён', renamed: 'переименован' }[file.change] ?? 'изменён';
    const cls = { added: 'text-success', removed: 'text-danger' }[file.change] ?? 'muted-text';
    const change = `<span class="${cls} text-sm">${label}${lines ? ' ' + lines : ''}</span>`;

    let badge;
    if (!file.skip_reason) {
      const platform = NewCheckPage.PLATFORMS[file.platform] ?? 'Java/TS';
      badge = `<span class="badge badge-tech-green">${Dom.escapeHtml(platform)}</span>`;
    } else {
      const skipLabel = NewCheckPage.SKIP_LABELS[file.skip_reason] ?? 'пропущен';
      const clsName = file.skip_reason === 'file_too_large' ? 'badge-skipped-warning' : 'badge-skipped';
      badge = `<span class="badge ${clsName}">${Dom.escapeHtml(skipLabel)}</span>`;
    }

    return `
      <div class="file-list-item ${file.skip_reason ? 'disabled-row' : ''} border-bottom py-2 flex-between align-center">
        <span class="file-path" title="${path}"><bdi>${path}</bdi></span>
        <span class="file-meta flex-align-center gap-3">${change} ${badge}</span>
      </div>
    `;
  }

  // Кнопка запуска и подсказка рядом: «Будет проверено N файлов по M правилам»
  updateLaunchState() {
    if (!this.startCheckBtn) return;
    if (!this.auth?.isLoggedIn) return;

    const hasProject = Boolean(this.selectedProjectId());
    const hasPullRequest = Boolean(this.selectedPrNumber);
    const hasFilesUi = Boolean(this.prFilesTitle);
    const toCheck = this.prFiles
      ? (this.prFiles.totals?.to_check ?? this.prFiles.files.filter(file => !file.skip_reason).length)
      : 0;
    const rules = this.categoriesList?.querySelectorAll('.rules-list input[type="checkbox"]:checked').length ?? 0;
    const filesReady = !hasFilesUi || Boolean(this.prFiles);
    this.startCheckBtn.disabled = !this.canStartAnalysis();

    if (!this.noFilesHint) return;
    if (!hasProject || !hasPullRequest) {
      this.noFilesHint.textContent = 'Выберите проект и Pull Request, чтобы запустить проверку';
    } else if (!filesReady) {
      this.noFilesHint.textContent = this.prFilesError && !this.prFilesError.classList.contains('hidden')
        ? 'Не удалось получить файлы Pull Request'
        : 'Загружаем файлы Pull Request…';
    } else if (rules === 0) {
      this.noFilesHint.textContent = 'Включите хотя бы одно правило';
    } else if (this.llmConsentMissing()) {
      this.noFilesHint.textContent = 'Подтвердите согласие на передачу кода провайдеру LLM или выключите проверки с LLM';
    } else if (!hasFilesUi) {
      this.noFilesHint.textContent = 'Можно запускать проверку';
    } else if (toCheck === 0) {
      this.noFilesHint.textContent = 'В Pull Request нет файлов Java или TypeScript для проверки';
    } else {
      this.noFilesHint.textContent =
        `Будет проверено ${toCheck} ${Format.plural(toCheck, 'файл', 'файла', 'файлов')} ` +
        `по ${rules} ${Format.plural(rules, 'правилу', 'правилам', 'правилам')}`;
    }
  }

  // Можно ли запускать проверку: нужны проект, PR, правила;
  // если блок файлов PR есть на странице — ещё и успешно загруженные файлы
  canStartAnalysis() {
    if (!this.auth?.isLoggedIn) return false;
    if (!this.selectedProjectId() || !this.selectedPrNumber) return false;
    if (this.prFilesTitle && !this.prFiles) return false;
    if (this.prFiles) {
      const toCheck = this.prFiles.totals?.to_check
        ?? this.prFiles.files.filter(file => !file.skip_reason).length;
      if (toCheck === 0) return false;
    }
    const rules = this.categoriesList?.querySelectorAll('.rules-list input[type="checkbox"]:not(:disabled):checked').length ?? 0;
    return rules > 0 && !this.llmConsentMissing();
  }

  // --- Файлы ---
  bindFileEvents() {
    this.browseFilesBtn?.addEventListener('click', () => {
      if (!this.requireLogin()) return;
      this.fileInput.click();
    });

    this.fileInput?.addEventListener('change', (e) => {
      this.addFiles(Array.from(e.target.files));
    });

    this.dropzone?.addEventListener('dragover', (e) => {
      e.preventDefault();
      this.dropzone.style.borderColor = 'var(--primary)';
    });

    this.dropzone?.addEventListener('dragleave', () => {
      this.dropzone.style.removeProperty('border-color');
    });

    this.dropzone?.addEventListener('drop', (e) => {
      e.preventDefault();
      this.dropzone.style.removeProperty('border-color');
      if (!this.requireLogin()) return;
      this.addFiles(Array.from(e.dataTransfer.files));
    });

    this.fileList?.addEventListener('click', (e) => {
      const removeBtn = e.target.closest('.file-remove-btn');
      if (removeBtn) this.removeFile(parseInt(removeBtn.dataset.index));
    });
  }

  addFiles(files) {
    this.selectedFiles = [...this.selectedFiles, ...files];
    this.renderFileList();
  }

  removeFile(index) {
    this.selectedFiles.splice(index, 1);
    this.renderFileList();
  }

  renderFileList() {
    if (this.selectedFiles.length === 0) {
      this.fileListContainer.classList.add('hidden');
      if (this.auth.isLoggedIn) this.updateLaunchState();
      return;
    }

    this.fileListContainer.classList.remove('hidden');
    this.fileList.innerHTML = '';
    this.fileCountLabel.textContent = `Выбрано ${this.selectedFiles.length} файла(ов)`;

    this.selectedFiles.forEach((file, index) => {
      const isTooLarge = file.size > 1000000;
      const sizeKb = Math.round(file.size / 1024);

      const row = document.createElement('div');
      row.className = `file-row ${isTooLarge ? 'warning-row' : ''}`;
      row.innerHTML = `
        <span>${Dom.escapeHtml(file.name)}</span>
        <div>
          ${isTooLarge ? '<span class="file-status-warn">Будет пропущен: больше 1 МБ</span>' : ''}
          <span style="color:var(--text-muted); font-size:0.8rem; margin-right:12px;">${sizeKb} КБ</span>
          <button class="file-remove-btn" data-index="${index}">&times;</button>
        </div>
      `;
      this.fileList.appendChild(row);
    });

    // Файлы сами по себе не дают права на запуск: нужны выбранные проект и PR
    if (this.auth.isLoggedIn) this.updateLaunchState();
  }

  // --- Настройки проверки: категории анализа и правила ---
  bindRuleEvents() {
    this.settingsRetryBtn?.addEventListener('click', () => this.loadSettings());
    // PUT /check-settings — сохранить выбранные категории в профиль проекта
    this.saveSettingsBtn?.addEventListener('click', () => this.saveSettings());
    this.settingsSaveRetryBtn?.addEventListener('click', () => this.saveSettings());

    // Категории рисуются из данных, поэтому события ловим на общем контейнере
    this.categoriesList?.addEventListener('click', (e) => {
      const toggle = e.target.closest('.accordion-toggle');
      if (!toggle || e.target.closest('.category-check')) return;
      toggle.closest('.accordion-item').classList.toggle('open');
    });

    this.categoriesList?.addEventListener('change', (e) => {
      const item = e.target.closest('.accordion-item');
      if (!item) return;

      if (e.target.classList.contains('category-checkbox')) {
        this.ruleCheckboxes(item).forEach(cb => {
          cb.checked = e.target.checked;
          const code = cb.closest('.rule-item')?.querySelector('.rule-code')?.textContent.trim();
          if (code && this.ruleTypes?.[code] === 'llm') this.llmRuleSelection[code] = cb.checked;
        });
      } else {
        const code = e.target.closest('.rule-item')?.querySelector('.rule-code')?.textContent.trim();
        if (code && this.ruleTypes?.[code] === 'llm') this.llmRuleSelection[code] = e.target.checked;
      }
      this.updateCategoryState(item);
      this.updateTotalBadge();
      // Выбор изменился — прошлые сообщения о сохранении больше не актуальны
      this.hideSaveMessages();
    });
  }

  // Загрузка настроек с бэкенда. Для проекта с настоящим UUID — его сохранённый профиль
  // (GET /check-settings), иначе — значения по умолчанию из каталога правил.
  async loadSettings() {
    const requestId = ++this.settingsRequestId;
    const projectId = this.selectedProjectId();

    this.currentProjectId = projectId;
    this.projectSettings = null;
    this.hideSaveMessages();
    this.renderRecommendation('');
    this.settingsLoading.classList.remove('hidden');
    this.settingsError.classList.add('hidden');
    this.totalRulesBadge.classList.add('hidden');
    this.settingsNoneSelected.classList.add('hidden');
    this.categoriesList.innerHTML = '';
    this.setSettingsAvailable(false);

    try {
      const [settings, ruleTypes] = await Promise.all([
        Api.getCheckSettings(projectId),
        Api.getRuleTypes()
      ]);
      // Пока ждали ответ, пользователь сменил проект или вышел из аккаунта
      if (requestId !== this.settingsRequestId) return;
      if (!settings?.categories?.length) throw new Error('Список категорий пуст');
      this.projectSettings = settings;
      this.ruleTypes = ruleTypes;
      this.renderCategories(settings.categories);
      this.renderRecommendation(settings.recommendation);
      this.setSettingsAvailable(true);
    } catch (err) {
      if (requestId !== this.settingsRequestId) return;
      console.error('Не удалось загрузить настройки проверки:', err);
      this.settingsError.classList.remove('hidden');
    } finally {
      if (requestId === this.settingsRequestId) this.settingsLoading.classList.add('hidden');
    }
  }

  // UUID выбранного проекта; для «+ Новый проект» и пустого списка — null
  selectedProjectId() {
    const option = this.projectSelect?.selectedOptions?.[0];
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
    const candidates = [this.projectSelect?.value, option?.dataset?.projectId];
    const value = candidates.find(candidate => uuid.test(candidate ?? ''));
    return value ?? null;
  }

  // Сохранение выбора категорий: PUT /check-settings.
  // При ошибке отмеченные чекбоксы не трогаем — выбор остаётся как был.
  async saveSettings() {
    if (this.saving || !this.settingsAvailable || !this.currentProjectId) return;

    const projectId = this.currentProjectId;
    const categories = this.categoriesForSave();
    this.hideSaveMessages();
    if (categories.length === 0) {
      this.settingsNoneSelected.classList.remove('hidden');
      return;
    }

    this.saving = true;
    this.updateSaveButton();
    try {
      const settings = await Api.saveCheckSettings(projectId, categories);
      // Пока сохраняли, пользователь сменил проект или вышел — ответ уже неактуален
      if (projectId !== this.currentProjectId) return;
      this.projectSettings = settings;
      // PUT сбрасывает индивидуальный выбор правил — показываем итоговое состояние с сервера
      this.categoriesList.innerHTML = '';
      this.renderCategories(settings.categories);
      this.renderRecommendation(settings.recommendation);
      this.settingsNoneSelected.classList.add('hidden');
      this.settingsSaved?.classList.remove('hidden');
    } catch (err) {
      if (projectId !== this.currentProjectId) return;
      console.error('Не удалось сохранить настройки проверки:', err);
      if (this.settingsSaveErrorText) {
        this.settingsSaveErrorText.textContent = err?.message
          || 'Не удалось сохранить выбор. Попробуйте ещё раз.';
      }
      this.settingsSaveError?.classList.remove('hidden');
    } finally {
      this.saving = false;
      this.updateSaveButton();
    }
  }

  // Категории, где отмечен хотя бы один доступный статический чекбокс
  categoriesForSave() {
    return [...this.categoriesList.querySelectorAll('.accordion-item')]
      .filter(item => item.querySelectorAll('.rules-list input[type="checkbox"]:not(:disabled):checked').length > 0)
      .map(item => item.dataset.category);
  }

  hideSaveMessages() {
    this.settingsSaved?.classList.add('hidden');
    this.settingsSaveError?.classList.add('hidden');
  }

  // Обоснование выбора категорий из поля recommendation ответа
  renderRecommendation(text) {
    if (!this.settingsRecommendation) return;
    this.settingsRecommendation.textContent = text || '';
    this.settingsRecommendation.classList.toggle('hidden', !text);
  }

  // Выход из аккаунта: настройки проекта больше не показываем
  resetSettings() {
    this.settingsRequestId++;
    this.currentProjectId = null;
    this.projectSettings = null;
    this.ruleTypes = {};
    this.llmRuleSelection = {};
    this.saving = false;
    this.categoriesList.innerHTML = '';
    this.settingsLoading.classList.add('hidden');
    this.settingsError.classList.add('hidden');
    this.totalRulesBadge.classList.add('hidden');
    this.settingsNoneSelected.classList.add('hidden');
    this.hideSaveMessages();
    this.renderRecommendation('');
    this.setSettingsAvailable(false);
    if (this.staticCheckMeta) this.staticCheckMeta.textContent = '';
  }

  // Кнопки сохранения/экспорта активны после загрузки настроек
  setSettingsAvailable(available) {
    this.settingsAvailable = available;
    this.settingsFooterButtons.forEach(btn => btn.disabled = !available);
    if (!available) this.settingsNoneSelected.classList.add('hidden');
    this.updateSaveButton();
  }

  // Сохранять можно только настройки реального проекта (PUT требует UUID)
  updateSaveButton() {
    if (!this.saveSettingsBtn) return;
    const canSave = this.settingsAvailable && Boolean(this.currentProjectId) && !this.saving;
    this.saveSettingsBtn.disabled = !canSave;
    this.saveSettingsBtn.title = this.currentProjectId
      ? ''
      : 'Сохранение доступно для проекта с привязкой к репозиторию';
    this.settingsProjectHint?.classList.toggle(
      'hidden',
      !this.settingsAvailable || Boolean(this.currentProjectId)
    );
  }

  // settings для POST /analyses: снимок текущего выбора в «Что проверять».
  // Бэкенд ждёт в rules только отключённые статические правила; LLM-правила
  // в этот объект не входят (core/docs/analyses.md).
  getLaunchSettings() {
    const disabled = this.getDisabledRuleCodes();
    const base = { rules: Object.fromEntries(disabled.map(code => [code, { enabled: false }])) };
    if (!this.llmSelected()) return base;
    return { ...base, llm: { enabled: true, consent: Boolean(this.llmConsentCheck?.checked) } };
  }

  renderCategories(categories) {
    categories.forEach(category => {
      const rules = category.rules || [];
      const item = document.createElement('div');
      item.className = 'accordion-item';
      item.dataset.category = category.id;

      const rulesHtml = rules.length
        ? rules.map(rule => this.ruleTemplate(rule)).join('')
        : '<div class="settings-empty">Для этой категории пока нет доступных правил</div>';

      item.innerHTML = `
        <div class="accordion-toggle">
          <span class="arrow">▶</span>
          <label class="category-check">
            <input type="checkbox" class="category-checkbox">
            <strong>${Dom.escapeHtml(category.title)}</strong>
          </label>
          <span class="accordion-subtext"></span>
        </div>
        <div class="accordion-content">
          <div class="rules-list">${rulesHtml}</div>
        </div>
      `;

      this.categoriesList.appendChild(item);
      this.updateCategoryState(item);
    });

    this.syncLlmRules();
    this.updateTotalBadge();
  }

  // available — правило можно выбрать, execution_available — оно выполняется в анализе PR
  // (core/docs/check-settings.md). LLM-правила включаются переключателем LLM: пока он
  // выключен, галочки недоступны; после включения их можно снимать по отдельности.
  ruleTemplate(rule) {
    const selectable = rule.available !== false;
    const executable = rule.execution_available !== false;
    const isLlm = this.ruleTypes?.[rule.code] === 'llm';
    const typeBadge = isLlm
      ? '<span class="badge badge-llm">LLM</span>'
      : '<span class="badge badge-code">Код</span>';
    const hint = !selectable
      ? (isLlm ? 'включается с LLM' : 'недоступно')
      : (executable ? '' : 'пока не выполняется');
    const itemClass = isLlm ? 'rule-llm-locked' : (selectable ? '' : 'rule-unavailable');
    return `
      <div class="rule-item ${itemClass}">
        <label>
          <input type="checkbox" ${rule.enabled && selectable ? 'checked' : ''} ${selectable ? '' : 'disabled'}>
          <span class="rule-code">${Dom.escapeHtml(rule.code)}</span>${Dom.escapeHtml(rule.title)}
          ${hint ? `<span class="rule-unavailable-hint">${hint}</span>` : ''}
        </label>
        <div class="flex-align-center gap-2">${typeBadge} <a href="#" class="text-btn">Подробнее</a></div>
      </div>
    `;
  }

  // Состояние LLM-правил: пока LLM выключена, галочки заблокированы; после включения
  // они отмечаются и их можно снимать. Снятая галочка уходит в settings.rules.enabled=false.
  syncLlmRules() {
    if (!this.categoriesList) return;
    const llmOn = this.llmSelected();
    this.root.querySelectorAll('.rule-item').forEach(item => {
      const code = item.querySelector('.rule-code')?.textContent.trim();
      if (!code || this.ruleTypes?.[code] !== 'llm') return;
      const checkbox = item.querySelector('input[type="checkbox"]');
      const hint = item.querySelector('.rule-unavailable-hint');
      item.classList.toggle('rule-llm-locked', !llmOn);
      if (checkbox) {
        checkbox.disabled = !llmOn;
        checkbox.checked = llmOn && this.llmRuleSelection[code] !== false;
      }
      if (hint) {
        hint.textContent = llmOn ? '' : 'включается с LLM';
        hint.classList.toggle('hidden', llmOn);
      }
    });
  }

  // Чекбоксы правил категории, которые пользователь может переключать
  ruleCheckboxes(item) {
    return item.querySelectorAll('.rules-list input[type="checkbox"]:not(:disabled)');
  }

  // Состояние категории: выбрана целиком, частично (indeterminate) или выключена
  // Состояние категории: выбрана целиком, частично (indeterminate) или выключена.
  // Чекбокс категории отражает выбираемые правила, подпись — все правила категории,
  // включая LLM: они отмечаются переключателем «Проверки с помощью LLM».
  updateCategoryState(item) {
    const selectable = this.ruleCheckboxes(item);
    const all = item.querySelectorAll('.rules-list input[type="checkbox"]');
    const checkedSelectable = [...selectable].filter(cb => cb.checked).length;
    const checkedAll = item.querySelectorAll('.rules-list input[type="checkbox"]:checked').length;
    const categoryCheckbox = item.querySelector('.category-checkbox');
    const subtext = item.querySelector('.accordion-subtext');

    categoryCheckbox.disabled = selectable.length === 0;
    categoryCheckbox.checked = selectable.length > 0 && checkedSelectable === selectable.length;
    categoryCheckbox.indeterminate = checkedSelectable > 0 && checkedSelectable < selectable.length;

    item.classList.toggle('category-off', checkedAll === 0);
    subtext.textContent = all.length
      ? `Включено ${checkedAll} из ${all.length}`
      : 'Нет доступных правил';
  }

  updateTotalBadge() {
    // Всего в справочнике 24 правила: счётчики учитывают статические и LLM-правила
    const all = [...this.categoriesList.querySelectorAll('.rules-list input[type="checkbox"]')];
    const checked = all.filter(cb => cb.checked);
    const selectableChecked = all.filter(cb => !cb.disabled && cb.checked);
    const categoriesOn = this.categoriesList.querySelectorAll('.accordion-item:not(.category-off)').length;
    const categoriesTotal = this.categoriesList.querySelectorAll('.accordion-item').length;

    this.totalRulesBadge.textContent =
      `Категорий: ${categoriesOn} из ${categoriesTotal} · правил: ${checked.length} из ${all.length}`;
    this.totalRulesBadge.classList.remove('hidden');
    this.settingsNoneSelected.classList.toggle('hidden', selectableChecked.length > 0);

    // Подпись под «Статическими проверками» в карточке «Что проверять»
    if (this.staticCheckMeta) {
      this.staticCheckMeta.textContent = `${all.length} ${this.pluralRules(all.length)} · включено ${checked.length}`;
    }
    this.updateLaunchState();
  }

  // «24 правила», «21 правило», «22 правила» — согласование числительного
  pluralRules(count) {
    const mod10 = count % 10;
    const mod100 = count % 100;
    if (mod10 === 1 && mod100 !== 11) return 'правило';
    if (mod10 >= 2 && mod10 <= 4 && (mod100 < 12 || mod100 > 14)) return 'правила';
    return 'правил';
  }

  // Коды отключённых правил для settings.rules запроса POST /analyses.
  // LLM-правила попадают сюда, только когда LLM включена и галочка снята;
  // при выключенной LLM они не выполняются и в rules не передаются.
  getDisabledRuleCodes() {
    const disabled = [];
    this.root.querySelectorAll('.rules-list input[type="checkbox"]:not(:checked)').forEach(cb => {
      const code = cb.closest('.rule-item')?.querySelector('.rule-code')?.textContent.trim();
      if (!code) return;
      if (this.ruleTypes?.[code] === 'llm' && !this.llmSelected()) return;
      disabled.push(code);
    });
    return disabled;
  }

  // --- LLM ---
  // Блок показывается, только если LLM настроена на сервере. Для облачного провайдера нужна галочка согласия.
  bindLlmEvents() {
    if (!this.llmEnableCheck || !this.llmConsentCheck) return;

    this.llmEnableCheck.addEventListener('change', () => {
      const isEnabled = this.llmEnableCheck.checked;
      this.llmConsentCheck.disabled = !isEnabled;

      if (!isEnabled) {
        this.llmConsentCheck.checked = false;
        this.llmConsentBox.classList.add('disabled');
      } else {
        this.llmConsentBox.classList.remove('disabled');
      }
      this.updateLaunchState();
      this.syncLlmRules();
      this.categoriesList.querySelectorAll('.accordion-item').forEach(item => this.updateCategoryState(item));
      this.updateTotalBadge();
    });
    this.llmConsentCheck.addEventListener('change', () => this.updateLaunchState());
    this.loadLlmConfig();
  }

  async loadLlmConfig() {
    const config = await Api.getConfig();
    const llm = config?.llm;
    this.llm = { available: Boolean(llm?.enabled), consentRequired: Boolean(llm?.consent_required) };
    this.llmBlock?.classList.toggle('hidden', !this.llm.available);
    this.llmConsentBox?.classList.toggle('hidden', !this.llm.consentRequired);
    if (this.llmConsentText && llm?.provider) {
      const provider = llm.provider === 'deepseek' ? 'DeepSeek' : llm.provider;
      this.llmConsentText.textContent = `Согласен на передачу фрагментов кода провайдеру ${provider}`
        + `${llm.model ? ` (модель ${llm.model})` : ''}. Найденные секреты маскируются до отправки.`;
    }
    if (!this.llm.available && this.llmEnableCheck) this.llmEnableCheck.checked = false;
    this.syncLlmRules();
    this.updateLaunchState();
  }

  llmSelected() {
    return this.llm.available && Boolean(this.llmEnableCheck?.checked);
  }

  llmConsentMissing() {
    return this.llmSelected() && this.llm.consentRequired && !this.llmConsentCheck?.checked;
  }

  // --- Запуск и доступ гостя ---
  bindStartEvents() {
    this.bannerLoginLink?.addEventListener('click', (e) => {
      e.preventDefault();
      this.authModal.open();
    });

    this.startCheckBtn?.addEventListener('click', () => this.start());
  }

  // «Запустить проверку»: POST /analyses. Ошибку запуска показываем рядом с кнопкой
  // (нет файлов Java/TS, нет доступа к репозиторию, PR закрыт или изменился, GitHub недоступен).
  async start() {
    if (!this.requireLogin()) return;
    if (!this.canStartAnalysis()) {
      this.updateLaunchState();
      return;
    }
    this.startCheckBtn.disabled = true;
    try {
      await this.onStartCheck();
    } catch (e) {
      console.error('Не удалось запустить проверку:', e);
      if (this.noFilesHint) {
        const field = e.details?.fields?.[0]?.code;
        this.noFilesHint.textContent = field === 'consent_required'
          ? 'Подтвердите согласие на передачу кода провайдеру LLM'
          : field === 'llm_unavailable'
            ? 'Проверки с LLM сейчас недоступны на сервере. Выключите их и запустите проверку снова.'
            : e.status === 422 && e.code === 'validation_error'
              ? 'Проверьте выбор проекта, Pull Request и правил'
              : (e.message || 'Не удалось запустить проверку. Попробуйте ещё раз.');
      }
    } finally {
      this.startCheckBtn.disabled = !this.canStartAnalysis();
    }
  }

  // true — пользователь вошёл; иначе открывает окно входа
  requireLogin() {
    if (this.auth.isLoggedIn) return true;
    this.authModal.open();
    return false;
  }

  renderAuthState() {
    const loggedIn = this.auth.isLoggedIn;
    this.guestBanner?.classList.toggle('hidden', loggedIn);
    this.projectSelectCard?.classList.toggle('hidden', !loggedIn);

    if (loggedIn) {
      if (this.startCheckBtn) this.startCheckBtn.textContent = 'Запустить проверку';
      // Сессия появилась — загружаем проекты, затем PR, файлы и настройки
      if (!this.wasLoggedIn) {
        this.loadProjects();
        this.loadPrFiles();
      }
      this.updateLaunchState();
    } else {
      if (this.startCheckBtn) {
        this.startCheckBtn.textContent = 'Войти и запустить проверку';
        this.startCheckBtn.disabled = false;
      }
      if (this.noFilesHint) this.noFilesHint.textContent = 'Войдите, чтобы выбрать Pull Request и запустить проверку';
      // Без сессии проекты, PR, файлы и настройки недоступны
      if (this.wasLoggedIn) {
        this.resetProjectState();
        this.resetSettings();
      }
      this.loadPrFiles();
      this.updateLaunchState();
    }

    this.wasLoggedIn = loggedIn;
  }
}

// Сколько файлов PR показывать сразу и добавлять по «Показать ещё» (limits.preview_files в GET /config)
NewCheckPage.PREVIEW_FILES = 50;

// platform из ответа → метка в строке файла
NewCheckPage.PLATFORMS = { java: 'Java', ts_backend: 'TS-бэкенд', react: 'React', angular: 'Angular' };

// skip_reason → метка в строке файла (макет «01 Новая проверка»)
NewCheckPage.SKIP_LABELS = {
  not_java_ts: 'пропущен: не Java/TS',
  file_too_large: 'пропущен: больше 1 МБ',
  removed: 'пропущен: файл удалён',
  service_file: 'служебный: определение платформы',
  declaration_file: 'пропущен: файл объявлений .d.ts',
  no_changes: 'пропущен: нет изменённых строк',
  excluded: 'пропущен: служебный каталог'
};

// skip_reason → короткая причина для строки «Пропущено N: …»
NewCheckPage.SKIP_SHORT = {
  not_java_ts: 'не Java/TS',
  file_too_large: 'больше 1 МБ',
  removed: 'удалён',
  service_file: 'служебный',
  declaration_file: 'файл объявлений',
  no_changes: 'без изменений',
  excluded: 'служебный каталог'
};
