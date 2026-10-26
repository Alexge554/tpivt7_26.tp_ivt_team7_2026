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

  // --- Правила (аккордеоны) ---
  bindRuleEvents() {
    this.root.querySelectorAll('.accordion-toggle').forEach(toggle => {
      toggle.addEventListener('click', (e) => {
        if (e.target.closest('.btn-toggle-all')) return;
        toggle.closest('.accordion-item').classList.toggle('open');
      });
    });

    this.root.querySelectorAll('.btn-toggle-all').forEach(btn => {
      btn.addEventListener('click', (e) => {
        e.stopPropagation();
        this.setGroupRules(btn.dataset.target, btn.dataset.action === 'on');
      });
    });

    this.root.querySelectorAll('.rules-list input[type="checkbox"]').forEach(cb => {
      cb.addEventListener('change', (e) => {
        this.updateGroupCount(e.target.closest('.rules-list'));
        this.updateTotalBadge();
      });
    });
  }

  setGroupRules(listId, enabled) {
    const list = this.$(listId);
    if (!list) return;

    const checkboxes = list.querySelectorAll('input[type="checkbox"]');
    checkboxes.forEach(cb => cb.checked = enabled);

    const countSpan = list.closest('.accordion-item').querySelector('.active-count');
    if (countSpan) countSpan.textContent = enabled ? checkboxes.length : 0;

    this.updateTotalBadge();
  }

  updateGroupCount(list) {
    const countSpan = list.closest('.accordion-item').querySelector('.active-count');
    const checkedInGroup = list.querySelectorAll('input[type="checkbox"]:checked').length;
    if (countSpan) countSpan.textContent = checkedInGroup;
  }

  updateTotalBadge() {
    const all = this.root.querySelectorAll('.rules-list input[type="checkbox"]');
    const checked = this.root.querySelectorAll('.rules-list input[type="checkbox"]:checked');
    if (this.totalRulesBadge) {
      this.totalRulesBadge.textContent = `Включено ${checked.length} из ${all.length} правил`;
    }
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
