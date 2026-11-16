// Page Object: «Новая проверка» — проект и Pull Request, файлы PR, правила, LLM, запуск
class NewCheckPage extends BasePage {
  constructor(authStore, authModal) {
    super('view-new-check');
    this.auth = authStore;
    this.authModal = authModal;

    // Вызывается при запуске проверки авторизованным пользователем (задаётся в app.js)
    this.onStartCheck = () => {};

    this.selectedFiles = [];

    // Элементы страницы
    this.guestBanner = this.$('guest-banner');
    this.bannerLoginLink = this.$('banner-login-link');
    this.projectSelectCard = this.$('project-select-card');
    this.projectSelect = this.$('project-select');
    this.newProjectForm = this.$('new-project-form');
    this.prFieldGroup = this.$('pr-field-group');
    this.prSelect = this.$('pr-select');
    this.prHint = this.$('pr-hint');
    this.dropzone = this.$('dropzone');
    this.fileInput = this.$('file-input');
    this.browseFilesBtn = this.$('browse-files-btn');
    this.fileListContainer = this.$('file-list-container');
    this.fileList = this.$('file-list');
    this.fileCountLabel = this.$('file-count-label');
    this.totalRulesBadge = this.$('total-rules-badge');
    this.categoriesList = this.$('categories-list');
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
    this.startCheckBtn = this.$('start-check-btn');
    this.noFilesHint = this.$('no-files-hint');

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
    // Ответ последнего запроса файлов; null — PR не выбран, идёт загрузка или ошибка
    this.prFiles = null;
    this.prFilesShown = NewCheckPage.PREVIEW_FILES;
    this.prFilesRequestId = 0;

    // Состояние поля Pull Request для обычного выбора проекта
    // (чтобы вернуть его после «+ Новый проект»)
    this.prOptionsHtml = this.prSelect?.innerHTML ?? '';
    this.prHintDefault = this.prHint?.textContent ?? '';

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
    this.projectSelect?.addEventListener('change', () => {
      this.renderProjectState();
      // Настройки принадлежат проекту: при его смене перечитываем их с бэкенда
      if (this.auth.isLoggedIn) this.loadSettings();
    });
    // Выбран другой PR — заново получаем его файлы
    this.prSelect?.addEventListener('change', () => this.loadPrFiles());
    this.renderProjectState();
  }

  // «+ Новый проект» раскрывает форму создания, но второй столбец карточки
  // (Pull Request) остаётся на месте с теми же label/select/hint.
  renderProjectState() {
    if (!this.projectSelect) return;

    const value = this.projectSelect.value;
    const isNewProject = value === 'new';
    const hasProject = Boolean(value) && !isNewProject;

    this.newProjectForm?.classList.toggle('hidden', !isNewProject);
    this.prFieldGroup?.classList.remove('hidden');

    if (!this.prSelect) return;

    if (hasProject) {
      this.prSelect.disabled = false;
      this.prSelect.innerHTML = this.prOptionsHtml;
      if (this.prHint) this.prHint.textContent = this.prHintDefault;
      this.loadPrFiles();
      return;
    }

    this.prSelect.disabled = true;
    this.prSelect.innerHTML = isNewProject
      ? '<option value="">Сначала создайте проект</option>'
      : '<option value="">Сначала выберите проект</option>';
    if (this.prHint) {
      this.prHint.textContent = isNewProject
        ? 'Список появится после создания проекта.'
        : 'Список появится после выбора проекта.';
    }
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

  // Номер выбранного PR или null
  selectedPrNumber() {
    const value = this.prSelect && !this.prSelect.disabled ? this.prSelect.value : '';
    return /^[1-9][0-9]*$/.test(value) ? Number(value) : null;
  }

  // Проект (UUID, если есть, иначе значение демонстрационного списка) — для запроса файлов
  selectedProjectKey() {
    const value = this.projectSelect?.value;
    if (!value || value === 'new') return null;
    return this.selectedProjectId() ?? value;
  }

  // Загружает файлы выбранного PR. Ответ устаревшего запроса (сменили PR/проект/вышли) игнорируется.
  async loadPrFiles() {
    const requestId = ++this.prFilesRequestId;
    const projectKey = this.selectedProjectKey();
    const number = this.selectedPrNumber();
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
    this.prFilesErrorTitle.textContent = title;
    this.prFilesErrorText.textContent = text;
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
      `<strong>Изменено ${changed} ${Format.plural(changed, 'файл', 'файла', 'файлов')}</strong> · будет проверено ${toCheck}`;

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
      const label = NewCheckPage.SKIP_LABELS[file.skip_reason] ?? 'пропущен';
      const cls = file.skip_reason === 'file_too_large' ? 'badge-skipped-warning' : 'badge-skipped';
      badge = `<span class="badge ${cls}">${Dom.escapeHtml(label)}</span>`;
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
    if (!this.startCheckBtn || !this.auth?.isLoggedIn) return;
    const toCheck = this.prFiles
      ? (this.prFiles.totals?.to_check ?? this.prFiles.files.filter(file => !file.skip_reason).length)
      : 0;
    const rules = this.categoriesList?.querySelectorAll('.rules-list input[type="checkbox"]:checked').length ?? 0;
    const ready = Boolean(this.prFiles) && toCheck > 0 && rules > 0;
    this.startCheckBtn.disabled = !ready;

    if (!this.noFilesHint) return;
    if (!this.prFiles) {
      this.noFilesHint.textContent = this.prFilesError && !this.prFilesError.classList.contains('hidden')
        ? 'Не удалось получить файлы Pull Request'
        : 'Выберите проект и Pull Request, чтобы запустить проверку';
    } else if (toCheck === 0) {
      this.noFilesHint.textContent = 'В Pull Request нет файлов Java или TypeScript для проверки';
    } else if (rules === 0) {
      this.noFilesHint.textContent = 'Включите хотя бы одно правило';
    } else {
      this.noFilesHint.textContent =
        `Будет проверено ${toCheck} ${Format.plural(toCheck, 'файл', 'файла', 'файлов')} ` +
        `по ${rules} ${Format.plural(rules, 'правилу', 'правилам', 'правилам')}`;
    }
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
      this.dropzone.style.borderColor = '#cbd5e1';
    });

    this.dropzone?.addEventListener('drop', (e) => {
      e.preventDefault();
      this.dropzone.style.borderColor = '#cbd5e1';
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
      if (this.auth.isLoggedIn) this.startCheckBtn.disabled = true;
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
        <span>${file.name}</span>
        <div>
          ${isTooLarge ? '<span class="file-status-warn">Будет пропущен: больше 1 МБ</span>' : ''}
          <span style="color:var(--text-muted); font-size:0.8rem; margin-right:12px;">${sizeKb} КБ</span>
          <button class="file-remove-btn" data-index="${index}">&times;</button>
        </div>
      `;
      this.fileList.appendChild(row);
    });

    if (this.auth.isLoggedIn) this.startCheckBtn.disabled = false;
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
        this.ruleCheckboxes(item).forEach(cb => cb.checked = e.target.checked);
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
      const settings = await Api.getCheckSettings(projectId);
      // Пока ждали ответ, пользователь сменил проект или вышел из аккаунта
      if (requestId !== this.settingsRequestId) return;
      if (!settings?.categories?.length) throw new Error('Список категорий пуст');
      this.projectSettings = settings;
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

  // UUID своего проекта: из data-project-id варианта списка, значения select
  // или параметра ?project= (пока список проектов в вебе демонстрационный).
  selectedProjectId() {
    const option = this.projectSelect?.selectedOptions?.[0];
    const candidates = [
      option?.dataset?.projectId,
      this.projectSelect?.value,
      new URLSearchParams(window.location.search).get('project')
    ];
    const uuid = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
    return candidates.find(value => uuid.test(value ?? '')) ?? null;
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
      .filter(item => item.querySelectorAll('.rules-list input[type="checkbox"]:checked').length > 0)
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

  // settings из ответа GET/PUT — объект для будущего POST /analyses по контракту
  getLaunchSettings() {
    if (this.projectSettings?.settings) return this.projectSettings.settings;
    const disabled = this.getDisabledRuleCodes();
    return { rules: Object.fromEntries(disabled.map(code => [code, { enabled: false }])) };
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

    this.updateTotalBadge();
  }

  ruleTemplate(rule) {
    const available = rule.available !== false;
    return `
      <div class="rule-item ${available ? '' : 'rule-unavailable'}">
        <label>
          <input type="checkbox" ${rule.enabled && available ? 'checked' : ''} ${available ? '' : 'disabled'}>
          <span class="rule-code">${Dom.escapeHtml(rule.code)}</span>${Dom.escapeHtml(rule.title)}
          ${available ? '' : '<span class="rule-unavailable-hint">недоступно</span>'}
        </label>
        <div class="flex-align-center gap-2"><span class="badge badge-code">Код</span> <a href="#" class="text-btn">Подробнее</a></div>
      </div>
    `;
  }

  // Чекбоксы правил категории, которые пользователь может переключать
  ruleCheckboxes(item) {
    return item.querySelectorAll('.rules-list input[type="checkbox"]:not(:disabled)');
  }

  // Состояние категории: выбрана целиком, частично (indeterminate) или выключена
  updateCategoryState(item) {
    const checkboxes = this.ruleCheckboxes(item);
    const checkedCount = item.querySelectorAll('.rules-list input[type="checkbox"]:checked').length;
    const categoryCheckbox = item.querySelector('.category-checkbox');
    const subtext = item.querySelector('.accordion-subtext');

    categoryCheckbox.disabled = checkboxes.length === 0;
    categoryCheckbox.checked = checkboxes.length > 0 && checkedCount === checkboxes.length;
    categoryCheckbox.indeterminate = checkedCount > 0 && checkedCount < checkboxes.length;

    item.classList.toggle('category-off', checkedCount === 0);
    subtext.textContent = checkboxes.length
      ? `Включено ${checkedCount} из ${checkboxes.length}`
      : 'Нет доступных правил';
  }

  updateTotalBadge() {
    const all = this.categoriesList.querySelectorAll('.rules-list input[type="checkbox"]:not(:disabled)');
    const total = this.categoriesList.querySelectorAll('.rules-list input[type="checkbox"]').length;
    const checked = this.categoriesList.querySelectorAll('.rules-list input[type="checkbox"]:checked');
    const categoriesOn = this.categoriesList.querySelectorAll('.accordion-item:not(.category-off)').length;
    const categoriesTotal = this.categoriesList.querySelectorAll('.accordion-item').length;

    this.totalRulesBadge.textContent =
      `Категорий: ${categoriesOn} из ${categoriesTotal} · правил: ${checked.length} из ${all.length}`;
    this.totalRulesBadge.classList.remove('hidden');
    this.settingsNoneSelected.classList.toggle('hidden', checked.length > 0);

    // Подпись под «Статическими проверками» в карточке «Что проверять»
    if (this.staticCheckMeta) {
      this.staticCheckMeta.textContent = `${total} ${this.pluralRules(total)} · включено ${checked.length}`;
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

  // Коды отключённых правил — для плашки «Не проверялись» в отчёте
  getDisabledRuleCodes() {
    const disabled = [];
    this.root.querySelectorAll('.rule-item input[type="checkbox"]:not(:checked)').forEach(cb => {
      const code = cb.closest('.rule-item')?.querySelector('.rule-code')?.textContent.trim();
      if (code) disabled.push(code);
    });
    return disabled;
  }

  // --- LLM ---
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
    });
  }

  // --- Запуск и доступ гостя ---
  bindStartEvents() {
    this.bannerLoginLink?.addEventListener('click', (e) => {
      e.preventDefault();
      this.authModal.open();
    });

    this.startCheckBtn?.addEventListener('click', () => {
      if (!this.requireLogin()) return;
      this.onStartCheck();
    });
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
      // Сессия появилась — подтягиваем настройки проекта и файлы выбранного PR с бэкенда
      if (!this.wasLoggedIn) {
        this.loadSettings();
        this.wasLoggedIn = true;
        this.loadPrFiles();
      }
      this.updateLaunchState();
    } else {
      if (this.startCheckBtn) {
        this.startCheckBtn.textContent = 'Войти и запустить проверку';
        this.startCheckBtn.disabled = false;
      }
      if (this.noFilesHint) this.noFilesHint.textContent = 'Войдите, чтобы выбрать Pull Request и запустить проверку';
      // Без сессии настройки проекта и файлы PR недоступны
      if (this.wasLoggedIn) {
        this.resetSettings();
        this.wasLoggedIn = false;
        this.loadPrFiles();
      }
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
