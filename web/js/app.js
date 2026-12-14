// Точка входа: создаёт сервисы, компоненты и страницы и связывает их между собой
document.addEventListener('DOMContentLoaded', async () => {
  const router = new Router();
  const auth = new AuthStore();

  for (const select of document.querySelectorAll('[data-category-options]')) {
    for (const [id, title] of CHECK_CATEGORIES) select.add(new Option(title, id));
  }

  // ПОЛНОСТЬЮ УБИРАЕМ new AuthModal(auth)!
  // Создаем "пустышку", которая при любой попытке вызова кидает сразу на GitHub
  const fakeModal = {
    open: () => Api.redirectToGithubLogin(),
    close: () => {}
  };

  // Передаем нашу пустышку вместо настоящей модалки
  const header = new Header(router, auth, fakeModal);

  // Страницы (Page Objects)
  const newCheckPage = new NewCheckPage(auth, fakeModal);
  const analysisPage = new AnalysisPage(router);
  const detailPage = new DetailPage();
  const reportPage = new ReportPage(router, detailPage);

  const rulesCatalogPage = new RulesCatalogPage();
  const ruleDetailPage = new RuleDetailPage();
  const projectPage = new ProjectPage();
  const qualityPage = new QualityPage();

  router.register('newCheck', newCheckPage);
  router.register('analysis', analysisPage);
  router.register('report', reportPage);
  router.register('rulesCatalog', rulesCatalogPage);
  router.register('ruleDetail', ruleDetailPage);
  router.register('project', projectPage);
  router.register('quality', qualityPage);

  newCheckPage.onProjectsChange = (projects, message) => header.renderProjects(projects, message);

  // «+ Новый проект» в шапке: открываем «Новую проверку» с формой создания проекта
  header.onAddProject = () => {
    router.show('newCheck');
    newCheckPage.openNewProjectForm();
  };

  // Сценарий: Новая проверка → Анализ и Отчёт (один адрес #/analyses/:id) → Замечание.
  // POST /analyses → 202 { id }; дальше страница анализа сама опрашивает статус (см. раздел 3а)
  const startAnalysis = async (body) => {
    const started = await Api.startAnalysis(body);
    newCheckPage.rememberProjectAnalysis(body.project_id, started);
    window.location.hash = ReportRoute.href(started.id);
  };

  newCheckPage.onStartCheck = () => {
    // project_id и pull_request_number — из выбранных в интерфейсе значений;
    // settings — объект из ответа GET/PUT /check-settings
    return startAnalysis({
      project_id: newCheckPage.selectedProjectId() ?? undefined,
      pull_request_number: newCheckPage.selectedPullRequestNumber() ?? undefined,
      settings: newCheckPage.getLaunchSettings()
    });
  };

  // «Запустить снова» после ошибки: тот же проект, Pull Request и правила
  analysisPage.onRestart = (body) => startAnalysis(body);

  // --- Элементы экранов Гостя и Правил ---
  const viewGuestLogin = document.getElementById('view-guest-login');
  const viewNewCheck = document.getElementById('view-new-check');

  const navRulesBtn = document.getElementById('nav-rules');
  const navNewCheckBtn = document.getElementById('nav-new-check');
  const guestLoginBtn = document.getElementById('guest-login-btn');
  const mainGithubBtn = document.getElementById('main-github-login-btn');
  const modalOverlay = document.getElementById('modal-overlay');

  // Жестко скрываем старое модальное окно на уровне DOM
  if (modalOverlay) {
    modalOverlay.style.display = 'none';
    modalOverlay.classList.add('hidden');
  }

  // 1. Синхронизация экранов при изменении состояния AuthStore
  auth.subscribe((store) => {
    if (modalOverlay) modalOverlay.classList.add('hidden');
    document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
    document.querySelectorAll('.nav-link').forEach(el => el.classList.remove('active'));

    if (!store.isLoggedIn) {
      document.body.classList.remove('rules-route');
      if (viewGuestLogin) viewGuestLogin.classList.remove('hidden');
      if (guestLoginBtn) guestLoginBtn.style.display = 'block';
      document.getElementById('user-dropdown-wrapper')?.classList.add('hidden');
      document.getElementById('projects-dropdown-wrapper')?.classList.add('hidden');
      qualityAccessFor = null;
      ['nav-quality', 'mob-nav-quality'].forEach(id => document.getElementById(id)?.classList.add('hidden'));
    } else {
      const onFlowPage = router.current === 'analysis' || router.current === 'report';
      // Адрес #/rules или #/rules/:ruleId (например, правило открыто в новой вкладке)
      const rulesRoute = RuleRoute.parse();
      // Адрес отчёта #/analyses/:id (ссылка на отчёт, перезагрузка страницы)
      const reportRoute = ReportRoute.parse();
      const appRoute = ProjectRoute.parse() || QualityRoute.parse();
      refreshQualityNav();
      if (appRoute) {
        showAppRoute();
      } else if (rulesRoute) {
        showRulesRoute(rulesRoute);
      } else if (reportRoute) {
        showAnalysisRoute(reportRoute);
      } else if (onFlowPage) {
        router.show(router.current);
      } else if (viewNewCheck) {
        viewNewCheck.classList.remove('hidden');
      }
      if (navNewCheckBtn && !onFlowPage && !rulesRoute && !reportRoute && !appRoute) navNewCheckBtn.classList.add('active');
      if (guestLoginBtn) guestLoginBtn.style.display = 'none';
      document.getElementById('user-dropdown-wrapper')?.classList.remove('hidden');
      document.getElementById('projects-dropdown-wrapper')?.classList.remove('hidden');
    }
  });

  // 2. Прямой редирект на авторизацию через GitHub OAuth2 по всем кнопкам входа
  const redirectToGithubHandler = (e) => {
    e.preventDefault();
    e.stopPropagation();
    Api.redirectToGithubLogin();
  };

  if (guestLoginBtn) guestLoginBtn.addEventListener('click', redirectToGithubHandler);
  if (mainGithubBtn) mainGithubBtn.addEventListener('click', redirectToGithubHandler);

  const startCheckBtn = document.getElementById('start-check-btn');
  if (startCheckBtn) {
    startCheckBtn.addEventListener('click', (e) => {
      if (!auth.isLoggedIn) {
        redirectToGithubHandler(e);
      }
    });
  }

  // 3. Каталог правил (#/rules) и страница правила (#/rules/:ruleId).
  // Переходы — через адрес: строка каталога, «← Каталог правил» и «← SEC-001 / SEC-003 →» — обычные ссылки,
  // а показ страницы — по событию hashchange. Так работают «Назад» в браузере и ссылки в новой вкладке.
  const isRulesPage = (name) => name === 'rulesCatalog' || name === 'ruleDetail';

  // Страница, на которую «Назад» вернёт с правила (и номер замечания, если правило открыли из карточки)
  let rulesReturnTo = null;

  const setNavActive = (btn) => {
    document.querySelectorAll('.nav-link').forEach(el => el.classList.remove('active'));
    btn?.classList.add('active');
  };

  const showRulesRoute = async (route) => {
    if (!isRulesPage(router.current) && !rulesReturnTo) {
      rulesReturnTo = { page: router.current };
    }
    document.body.classList.add('rules-route');
    detailPage.close();
    setNavActive(navRulesBtn);

    if (route.page === 'catalog') {
      // Сначала показываем страницу: так виден скелетон, пока идёт загрузка GET /rules
      router.show('rulesCatalog');
      await rulesCatalogPage.load();
    } else {
      await ruleDetailPage.open(route.ruleId);
      router.show('ruleDetail');
    }
  };

  // Адрес больше не относится к правилам («Назад» в браузере) — возвращаем исходную страницу
  const leaveRules = () => {
    document.body.classList.remove('rules-route');
    const target = rulesReturnTo;
    rulesReturnTo = null;

    if (target?.page && !isRulesPage(target.page) && target.page !== 'newCheck') {
      setNavActive(null);
      router.show(target.page);
      if (target.issueIndex !== undefined) detailPage.showIssue(target.issueIndex);
    } else {
      setNavActive(navNewCheckBtn);
      router.show('newCheck');
    }
  };

  window.addEventListener('hashchange', () => {
    if (!auth.isLoggedIn) return;
    const route = RuleRoute.parse();
    if (route) {
      showRulesRoute(route);
    } else if (isRulesPage(router.current)) {
      leaveRules();
    }
  });

  // Пункт меню «Правила» → каталог
  navRulesBtn?.addEventListener('click', (e) => {
    e.preventDefault();
    if (!auth.isLoggedIn) return;
    if (RuleRoute.parse()?.page === 'catalog') {
      showRulesRoute({ page: 'catalog' });
    } else {
      window.location.hash = RuleRoute.href();
    }
  });

  // «Новая проверка» и логотип показывает Header; здесь только убираем адрес правила или отчёта,
  // чтобы перезагрузка не вернула на них, а «Назад» — вернула
  const clearRulesAddress = () => {
    document.body.classList.remove('rules-route');
    if (!auth.isLoggedIn || (!RuleRoute.parse() && !ReportRoute.parse() && !ProjectRoute.parse() && !QualityRoute.parse())) return;
    rulesReturnTo = null;
    history.pushState(null, '', window.location.pathname + window.location.search);
    setNavActive(navNewCheckBtn);
  };
  [navNewCheckBtn, document.getElementById('logo-btn'), document.getElementById('mob-nav-new')]
    .forEach(el => el?.addEventListener('click', clearRulesAddress));

  // «Подробнее» в блоке «Что проверять» открывает правило в новой вкладке, форма не меняется.
  // Строки правил рисуются после загрузки настроек, поэтому слушаем клики на всей странице
  viewNewCheck?.addEventListener('click', (e) => {
    const link = e.target.closest('.rule-item .text-btn');
    if (!link) return;
    e.preventDefault();
    const ruleId = link.closest('.rule-item')?.querySelector('.rule-code')?.textContent.trim();
    if (ruleId) window.open(RuleRoute.url(ruleId), '_blank', 'noopener');
  });

  // «Подробнее о правиле» в карточке замечания → правило этого замечания; «Назад» вернёт к карточке
  detailPage.onRuleLink = () => {
    const issue = detailPage.issues[detailPage.currentIndex];
    if (!issue) return;
    rulesReturnTo = { page: router.current, issueIndex: detailPage.currentIndex };
    window.location.hash = RuleRoute.href(issue.rule);
  };

  // 3а. Анализ и отчёт — один адрес #/analyses/:id («Описание страниц», экраны 2–3): пока статус queued
  // или running, показывается панель «Идёт анализ»; после completed та же страница показывает отчёт.
  // Фильтры отчёта хранит адрес, поэтому ссылкой можно поделиться, а «Назад» возвращает те же фильтры
  const projectsNavBtn = document.getElementById('projects-dropdown-btn');
  const isAnalysisPage = (name) => name === 'analysis' || name === 'report';

  const showReport = async (route, analysis, error) => {
    router.show('report');
    await reportPage.open(route, analysis, error);
  };

  const showAnalysisRoute = async (route) => {
    document.body.classList.remove('rules-route');
    // Анализ в проекте — активен пункт «Проекты» («Меню и навигация»)
    setNavActive(projectsNavBtn);

    let analysis;
    try {
      analysis = await Api.getAnalysis(route.analysisId);
    } catch (error) {
      if (ReportRoute.parse()?.analysisId === route.analysisId) await showReport(route, null, error);
      return;
    }
    // Пока ждали ответ, пользователь мог уйти на другой адрес
    if (ReportRoute.parse()?.analysisId !== route.analysisId) return;

    if (analysis && analysis.status !== 'completed') {
      router.show('analysis');
      await analysisPage.open(analysis);
      return;
    }
    // completed — отчёт; анализа нет — отчёт покажет «Анализ не найден или удалён»
    await showReport(route, analysis);
  };

  // Анализ завершился — на том же адресе без перезагрузки показываем отчёт
  analysisPage.onComplete = (analysis) => {
    const route = ReportRoute.parse();
    if (route?.analysisId !== analysis.id) return;
    reportPage.invalidate();
    showReport(route, analysis);
  };
  analysisPage.onNotFound = () => {
    const route = ReportRoute.parse();
    if (route) showReport(route, null);
  };

  const leaveAnalysis = () => {
    detailPage.close();
    setNavActive(navNewCheckBtn);
    router.show('newCheck');
  };

  window.addEventListener('hashchange', () => {
    if (!auth.isLoggedIn) return;
    const route = ReportRoute.parse();
    if (route) {
      showAnalysisRoute(route);
    } else if (isAnalysisPage(router.current) && !RuleRoute.parse()) {
      // «Назад» в браузере с анализа или отчёта
      leaveAnalysis();
    }
  });

  // «← Новая проверка» на анализе и отчёте: адрес убираем, «Назад» вернёт на него.
  // Анализ при этом продолжается — страницу можно открыть позже по ссылке
  const backToNewCheck = () => {
    history.pushState(null, '', window.location.pathname + window.location.search);
    leaveAnalysis();
  };
  reportPage.onBack = backToNewCheck;
  analysisPage.onBack = backToNewCheck;

  // 3б. Страница проекта (#/projects/:id/settings, подавленные замечания) и «Качество правил» (#/quality).
  // Обработчик стоит после обработчиков правил и отчёта: они сначала уводят со своих страниц, потом
  // здесь показывается нужная
  const navQualityBtn = document.getElementById('nav-quality');
  const mobNavQualityBtn = document.getElementById('mob-nav-quality');
  const isAppPage = (name) => name === 'project' || name === 'quality';

  // Пункт «Качество правил» виден только команде (GET /quality/access); проверяем один раз за вход
  let qualityAccessFor = null;
  function refreshQualityNav() {
    if (qualityAccessFor === auth.currentUser) return;
    qualityAccessFor = auth.currentUser;
    [navQualityBtn, mobNavQualityBtn].forEach(btn => btn?.classList.add('hidden'));
    Api.getQualityAccess().then(allowed => {
      if (qualityAccessFor !== auth.currentUser) return;
      [navQualityBtn, mobNavQualityBtn].forEach(btn => btn?.classList.toggle('hidden', !allowed));
    });
  }

  function showAppRoute() {
    const projectRoute = ProjectRoute.parse();
    if (projectRoute) {
      document.body.classList.remove('rules-route');
      detailPage.close();
      setNavActive(projectsNavBtn);
      router.show('project');
      projectPage.open(projectRoute.projectId);
      return true;
    }
    if (QualityRoute.parse()) {
      document.body.classList.remove('rules-route');
      detailPage.close();
      setNavActive(navQualityBtn);
      router.show('quality');
      qualityPage.open();
      return true;
    }
    return false;
  }

  window.addEventListener('hashchange', () => {
    if (!auth.isLoggedIn) return;
    if (showAppRoute()) return;
    if (isAppPage(router.current) && !RuleRoute.parse() && !ReportRoute.parse()) {
      setNavActive(navNewCheckBtn);
      router.show('newCheck');
    }
  });

  const openQuality = (e) => {
    e.preventDefault();
    document.getElementById('mobile-drawer')?.classList.add('hidden');
    if (!auth.isLoggedIn) return;
    if (QualityRoute.parse()) showAppRoute();
    else window.location.hash = QualityRoute.href();
  };
  navQualityBtn?.addEventListener('click', openQuality);
  mobNavQualityBtn?.addEventListener('click', openQuality);

  document.getElementById('project-back-btn')?.addEventListener('click', (e) => {
    e.preventDefault();
    history.pushState(null, '', window.location.pathname + window.location.search);
    setNavActive(navNewCheckBtn);
    router.show('newCheck');
  });

  // 4. Выход из аккаунта (отзыв сессии на бэкенде + возврат на страницу гостя)
  const logoutBtn = document.getElementById('logout-btn');
  const mobLogoutBtn = document.getElementById('mob-logout-btn');

  const logoutHandler = async (e) => {
    e.preventDefault();
    e.stopPropagation();
    document.getElementById('user-dropdown')?.classList.add('hidden');
    await auth.logout();
  };

  if (logoutBtn) logoutBtn.addEventListener('click', logoutHandler);
  if (mobLogoutBtn) mobLogoutBtn.addEventListener('click', logoutHandler);

  // 5. Мгновенно показываем страницу гостя при старте, а затем проверяем сессию бэкенда
  auth.notify();
  await auth.checkSession();
});
