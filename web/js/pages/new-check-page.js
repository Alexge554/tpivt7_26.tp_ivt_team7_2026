// Page Object: «Новая проверка» — проект, загрузка файлов, правила, LLM, запуск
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
    this.settingsFooterButtons = this.root.querySelectorAll('#settings-card .card-footer-buttons button');
    this.llmEnableCheck = this.$('llm-enable-check');
    this.llmConsentCheck = this.$('llm-consent-check');
    this.llmConsentBox = this.$('llm-consent-box');
    this.startCheckBtn = this.$('start-check-btn');
    this.noFilesHint = this.$('no-files-hint');

    this.bindFileEvents();
    this.bindRuleEvents();
    this.bindLlmEvents();
    this.bindStartEvents();
    this.auth.subscribe(() => this.renderAuthState());
    this.loadSettings();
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
    });
  }

  async loadSettings() {
    this.settingsLoading.classList.remove('hidden');
    this.settingsError.classList.add('hidden');
    this.totalRulesBadge.classList.add('hidden');
    this.categoriesList.innerHTML = '';
    this.setSettingsAvailable(false);

    try {
      const settings = await Api.getCheckSettings();
      if (!settings?.categories?.length) throw new Error('Список категорий пуст');
      this.renderCategories(settings.categories);
      this.setSettingsAvailable(true);
    } catch (err) {
      console.error('Не удалось загрузить настройки проверки:', err);
      this.settingsError.classList.remove('hidden');
    } finally {
      this.settingsLoading.classList.add('hidden');
    }
  }

  // Кнопки сохранения/экспорта настроек имеют смысл, только когда настройки загружены
  setSettingsAvailable(available) {
    this.settingsFooterButtons.forEach(btn => btn.disabled = !available);
    if (!available) this.settingsNoneSelected.classList.add('hidden');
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
        <a href="#" class="text-btn">Подробнее</a>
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
    const checked = this.categoriesList.querySelectorAll('.rules-list input[type="checkbox"]:checked');
    const categoriesOn = this.categoriesList.querySelectorAll('.accordion-item:not(.category-off)').length;
    const categoriesTotal = this.categoriesList.querySelectorAll('.accordion-item').length;

    this.totalRulesBadge.textContent =
      `Категорий: ${categoriesOn} из ${categoriesTotal} · правил: ${checked.length} из ${all.length}`;
    this.totalRulesBadge.classList.remove('hidden');
    this.settingsNoneSelected.classList.toggle('hidden', checked.length > 0);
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
      if (this.noFilesHint) this.noFilesHint.textContent = 'Добавьте файлы, чтобы запустить проверку';
    } else {
      if (this.startCheckBtn) {
        this.startCheckBtn.textContent = 'Войти и запустить проверку';
        this.startCheckBtn.disabled = false;
      }
      if (this.noFilesHint) this.noFilesHint.textContent = 'Войдите и добавьте файлы, чтобы запустить проверку';
    }
  }
}
