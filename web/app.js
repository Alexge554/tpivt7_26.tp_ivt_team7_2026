document.addEventListener('DOMContentLoaded', () => {
  const views = {
    newCheck: document.getElementById('view-new-check'),
    analysis: document.getElementById('view-analysis'),
    report: document.getElementById('view-report'),
    detail: document.getElementById('view-detail')
  };

  window.showPage = function(pageName) {
    Object.values(views).forEach(v => v?.classList.add('hidden'));
    views[pageName]?.classList.remove('hidden');
    window.scrollTo(0, 0);
  };

  function escapeHtml(str) {
    if (!str) return '';
    return str
      .replace(/&/g, "&amp;")
      .replace(/</g, "&lt;")
      .replace(/>/g, "&gt;")
      .replace(/"/g, "&quot;")
      .replace(/'/g, "&#039;");
  }

  // Функция сбора отключённых правил для формирования плашки в отчёте
  function getDisabledRuleCodes() {
    const disabled = [];
    document.querySelectorAll('.rule-item input[type="checkbox"]:not(:checked)').forEach(cb => {
      const code = cb.closest('.rule-item')?.querySelector('.rule-code')?.textContent.trim();
      if (code) disabled.push(code);
    });
    return disabled;
  }

  // Навигация
  document.getElementById('nav-new-check')?.addEventListener('click', () => window.showPage('newCheck'));
  document.getElementById('logo-btn')?.addEventListener('click', () => window.showPage('newCheck'));
  document.getElementById('mob-nav-new')?.addEventListener('click', () => {
    window.showPage('newCheck');
    document.getElementById('mobile-drawer')?.classList.add('hidden');
  });

  document.getElementById('mobile-menu-btn')?.addEventListener('click', () => {
    document.getElementById('mobile-drawer')?.classList.toggle('hidden');
  });

  // --- ЭКРАН 1: ФАЙЛЫ И ОБЯЗАТЕЛЬНАЯ АВТОРИЗАЦИЯ ---
  let selectedFiles = [];
  const dropzone = document.getElementById('dropzone');
  const fileInput = document.getElementById('file-input');
  const browseFilesBtn = document.getElementById('browse-files-btn');
  const fileListContainer = document.getElementById('file-list-container');
  const fileList = document.getElementById('file-list');
  const fileCountLabel = document.getElementById('file-count-label');
  const startCheckBtn = document.getElementById('start-check-btn');

  browseFilesBtn?.addEventListener('click', () => {
    if (!Auth.isLoggedIn) {
      Auth.openModal();
      return;
    }
    fileInput.click();
  });

  fileInput?.addEventListener('change', (e) => {
    handleFiles(Array.from(e.target.files));
  });

  dropzone?.addEventListener('dragover', (e) => {
    e.preventDefault();
    dropzone.style.borderColor = 'var(--primary)';
  });

  dropzone?.addEventListener('dragleave', () => {
    dropzone.style.borderColor = '#cbd5e1';
  });

  dropzone?.addEventListener('drop', (e) => {
    e.preventDefault();
    dropzone.style.borderColor = '#cbd5e1';
    if (!Auth.isLoggedIn) {
      Auth.openModal();
      return;
    }
    handleFiles(Array.from(e.dataTransfer.files));
  });

  function handleFiles(files) {
    selectedFiles = [...selectedFiles, ...files];
    renderFileList();
  }

  function renderFileList() {
    if (selectedFiles.length === 0) {
      fileListContainer.classList.add('hidden');
      if (Auth.isLoggedIn) startCheckBtn.disabled = true;
      return;
    }

    fileListContainer.classList.remove('hidden');
    fileList.innerHTML = '';
    fileCountLabel.textContent = `Выбрано ${selectedFiles.length} файла(ов)`;

    selectedFiles.forEach((file, index) => {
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
      fileList.appendChild(row);
    });

    document.querySelectorAll('.file-remove-btn').forEach(btn => {
      btn.addEventListener('click', (e) => {
        const idx = parseInt(e.target.dataset.index);
        selectedFiles.splice(idx, 1);
        renderFileList();
      });
    });

    if (Auth.isLoggedIn) startCheckBtn.disabled = false;
  }

  // --- ЛОГИКА АККОРДЕОНОВ И ПРАВИЛ ---
  document.querySelectorAll('.accordion-toggle').forEach(toggle => {
    toggle.addEventListener('click', (e) => {
      if (e.target.closest('.btn-toggle-all')) return;
      
      const item = toggle.closest('.accordion-item');
      item.classList.toggle('open');
    });
  });

  document.querySelectorAll('.btn-toggle-all').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.stopPropagation();
      const targetId = btn.dataset.target;
      const action = btn.dataset.action;
      const list = document.getElementById(targetId);
      
      if (!list) return;

      const checkboxes = list.querySelectorAll('input[type="checkbox"]');
      checkboxes.forEach(cb => cb.checked = (action === 'on'));

      const accordionItem = list.closest('.accordion-item');
      const countSpan = accordionItem.querySelector('.active-count');
      if (countSpan) {
        countSpan.textContent = action === 'on' ? checkboxes.length : 0;
      }

      updateTotalBadge();
    });
  });

  function updateTotalBadge() {
    const allCheckboxes = document.querySelectorAll('.rules-list input[type="checkbox"]');
    const checked = document.querySelectorAll('.rules-list input[type="checkbox"]:checked');
    const totalBadge = document.getElementById('total-rules-badge');
    if (totalBadge) {
      totalBadge.textContent = `Включено ${checked.length} из ${allCheckboxes.length} правил`;
    }
  }

  document.querySelectorAll('.rules-list input[type="checkbox"]').forEach(cb => {
    cb.addEventListener('change', (e) => {
      const list = e.target.closest('.rules-list');
      const accordionItem = list.closest('.accordion-item');
      const countSpan = accordionItem.querySelector('.active-count');
      const checkedInGroup = list.querySelectorAll('input[type="checkbox"]:checked').length;
      if (countSpan) countSpan.textContent = checkedInGroup;

      updateTotalBadge();
    });
  });

  // --- ЧЕКБОКСЫ LLM ---
  const llmEnableCheck = document.getElementById('llm-enable-check');
  const llmConsentCheck = document.getElementById('llm-consent-check');
  const llmConsentBox = document.getElementById('llm-consent-box');

  if (llmEnableCheck && llmConsentCheck) {
    llmEnableCheck.addEventListener('change', () => {
      const isEnabled = llmEnableCheck.checked;
      llmConsentCheck.disabled = !isEnabled;
      
      if (!isEnabled) {
        llmConsentCheck.checked = false;
        llmConsentBox.classList.add('disabled');
      } else {
        llmConsentBox.classList.remove('disabled');
      }
    });
  }

  // КНОПКА ЗАПУСКА ПРОВЕРКИ (Защита гостя)
  startCheckBtn?.addEventListener('click', () => {
    if (!Auth.isLoggedIn) {
      Auth.openModal();
      return;
    }
    window.showPage('analysis');
    runAnalysisSimulation();
  });

  document.getElementById('cancel-to-new-check')?.addEventListener('click', () => window.showPage('newCheck'));
  document.getElementById('cancel-analysis-btn')?.addEventListener('click', () => window.showPage('newCheck'));

  function runAnalysisSimulation() {
    const fill = document.getElementById('progress-fill');
    const stageTitle = document.getElementById('current-stage-title');
    const filesCount = document.getElementById('progress-files-count');
    const stepRules = document.getElementById('step-rules');
    const stepLlm = document.getElementById('step-llm');
    const stepReport = document.getElementById('step-report');

    let progress = 10;
    fill.style.width = '10%';

    const timer = setInterval(() => {
      progress += 20;
      fill.style.width = `${progress}%`;

      if (progress === 50) {
        stageTitle.textContent = 'Этап «Проверка LLM»';
        filesCount.textContent = 'Обработка ответов модели...';
        stepRules?.classList.add('completed');
        stepLlm?.classList.add('active');
      }

      if (progress >= 100) {
        clearInterval(timer);
        stepLlm?.classList.add('completed');
        stepReport?.classList.add('completed');
        loadReportData();
        window.showPage('report');
      }
    }, 600);
  }

  // --- ЭКРАН 3 И 4: ОТЧЁТ И ДЕТАЛИЗАЦИЯ ---
  let allIssues = [];
  let currentIssueIndex = 0;

  async function loadReportData() {
    allIssues = await Api.getReportIssues();
    
    // Динамическое обновление плашки "Не проверялись"
    const disabledCodes = getDisabledRuleCodes();
    const warningBanner = document.getElementById('report-warning-banner');
    
    if (warningBanner) {
      if (disabledCodes.length > 0) {
        warningBanner.textContent = `⚠️ Не проверялись: ${disabledCodes.join(', ')} — отключено в настройках проекта.`;
        warningBanner.classList.remove('hidden');
      } else {
        warningBanner.classList.add('hidden');
      }
    }

    renderReportTable(allIssues);
  }

  function renderReportTable(issues) {
    const tbody = document.getElementById('report-table-body');
    const countLabel = document.getElementById('showing-count-label');
    if (!tbody) return;

    tbody.innerHTML = '';
    countLabel.textContent = `Показано ${issues.length} из ${allIssues.length} замечаний`;

    issues.forEach((issue) => {
      const tr = document.createElement('tr');
      const badgeClass = `badge-${issue.severity.toLowerCase()}`;

      tr.innerHTML = `
        <td><span class="badge ${badgeClass}">${issue.severity}</span></td>
        <td>
          <strong>${issue.rule}</strong><br>
          <small style="color:var(--text-muted);">${issue.ruleTitle}</small>
        </td>
        <td style="font-family:var(--font-code); font-size:0.8rem;">
          .../${issue.file.split('/').pop()}:${issue.line}
        </td>
        <td>${issue.message}</td>
        <td>${issue.llmVerified ? `<span class="badge badge-llm">LLM ${issue.llmConfidence}%</span>` : '—'}</td>
      `;

      tr.addEventListener('click', () => {
        const targetIndex = allIssues.findIndex(i => i.id === issue.id);
        openIssueDetail(targetIndex !== -1 ? targetIndex : 0);
      });

      tbody.appendChild(tr);
    });
  }

  // Фильтры
  document.getElementById('filter-severity')?.addEventListener('change', applyFilters);
  document.getElementById('filter-llm-only')?.addEventListener('change', applyFilters);
  document.getElementById('filter-path-input')?.addEventListener('input', applyFilters);

  function applyFilters() {
    const sev = document.getElementById('filter-severity').value;
    const llmOnly = document.getElementById('filter-llm-only').checked;
    const query = document.getElementById('filter-path-input').value.toLowerCase();

    const filtered = allIssues.filter(i => {
      if (sev !== 'all' && i.severity !== sev) return false;
      if (llmOnly && !i.llmVerified) return false;
      if (query && !i.file.toLowerCase().includes(query)) return false;
      return true;
    });

    renderReportTable(filtered);
  }

  document.getElementById('reset-filters-btn')?.addEventListener('click', () => {
    document.getElementById('filter-severity').value = 'all';
    document.getElementById('filter-llm-only').checked = false;
    document.getElementById('filter-path-input').value = '';
    renderReportTable(allIssues);
  });

  document.getElementById('export-json-btn')?.addEventListener('click', () => {
    Api.downloadFile('report.json', JSON.stringify(allIssues, null, 2));
  });

  // --- ДИНАМИЧЕСКИЙ ПРОСМОТР ОШИБОК ---
  function openIssueDetail(index) {
    if (index < 0 || index >= allIssues.length) return;
    
    currentIssueIndex = index;
    const issue = allIssues[currentIssueIndex];

    window.showPage('detail');

    document.getElementById('detail-title').textContent = `${issue.rule} ${issue.ruleTitle}`;
    document.getElementById('detail-file-path').textContent = `${issue.file} строка ${issue.line}`;
    document.getElementById('detail-what-wrong').textContent = issue.message;
    document.getElementById('detail-how-fix').textContent = issue.howFix;

    const ruleLink = document.getElementById('detail-rule-link');
    if (ruleLink) {
      ruleLink.textContent = `Подробнее о правиле ${issue.rule}`;
    }

    const codeSnippet = document.getElementById('detail-code-snippet');
    if (codeSnippet && issue.lines) {
      codeSnippet.innerHTML = issue.lines.map(l => 
        `<span class="line ${l.isError ? 'error-line' : ''}"><span class="line-num">${l.num}</span> ${escapeHtml(l.text)}</span>`
      ).join('\n');
    }

    const diffContainer = document.getElementById('detail-diff-viewer');
    if (diffContainer) {
      let diffHtml = '';
      if (issue.diffRemoved) {
        issue.diffRemoved.forEach(rem => {
          diffHtml += `<div class="diff-line removed">-   ${escapeHtml(rem)}</div>`;
        });
      }
      if (issue.diffAdded) {
        issue.diffAdded.forEach(add => {
          diffHtml += `<div class="diff-line added">+   ${escapeHtml(add)}</div>`;
        });
      }
      diffContainer.innerHTML = diffHtml;
    }

    const badgesContainer = document.getElementById('detail-badges');
    if (badgesContainer) {
      const badgeClass = `badge-${issue.severity.toLowerCase()}`;
      badgesContainer.innerHTML = `
        <span class="badge ${badgeClass}">${issue.severity}</span>
        <span class="badge badge-category">${issue.category}</span>
        ${issue.llmVerified ? `<span class="badge badge-llm">Подтверждено LLM · уверенность ${issue.llmConfidence}%</span>` : ''}
      `;
    }

    const prevBtn = document.getElementById('prev-issue-btn');
    const nextBtn = document.getElementById('next-issue-btn');

    if (prevBtn) prevBtn.disabled = (currentIssueIndex === 0);
    if (nextBtn) nextBtn.disabled = (currentIssueIndex === allIssues.length - 1);
  }

  document.getElementById('prev-issue-btn')?.addEventListener('click', () => {
    if (currentIssueIndex > 0) openIssueDetail(currentIssueIndex - 1);
  });

  document.getElementById('next-issue-btn')?.addEventListener('click', () => {
    if (currentIssueIndex < allIssues.length - 1) openIssueDetail(currentIssueIndex + 1);
  });

  document.getElementById('detail-back-to-report')?.addEventListener('click', () => window.showPage('report'));
  document.getElementById('report-back-btn')?.addEventListener('click', () => window.showPage('newCheck'));

  document.getElementById('copy-path-btn')?.addEventListener('click', () => {
    const path = document.getElementById('detail-file-path').textContent;
    navigator.clipboard.writeText(path);
    alert('Путь скопирован в буфер обмена!');
  });

  document.getElementById('copy-patch-btn')?.addEventListener('click', () => {
    alert('Патч скопирован в буфер обмена!');
  });
});