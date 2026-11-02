// Точка входа: создаёт сервисы, компоненты и страницы и связывает их между собой
document.addEventListener('DOMContentLoaded', async () => {
  const router = new Router();
  const auth = new AuthStore();

  // ПОЛНОСТЬЮ УБИРАЕМ new AuthModal(auth)!
  // Создаем "пустышку", которая при любой попытке вызова кидает сразу на GitHub
  const fakeModal = {
    open: () => Api.redirectToGithubLogin(),
    close: () => {}
  };

  // Передаем нашу пустышку вместо настоящей модалки
  new Header(router, auth, fakeModal);

  // Страницы (Page Objects)
  const newCheckPage = new NewCheckPage(auth, fakeModal);
  const analysisPage = new AnalysisPage(router);
  const detailPage = new DetailPage();
  const reportPage = new ReportPage(router, detailPage);

  router.register('newCheck', newCheckPage);
  router.register('analysis', analysisPage);
  router.register('report', reportPage);

  // Сценарий: Новая проверка → Анализ → Отчёт → Замечание
  newCheckPage.onStartCheck = () => {
    router.show('analysis');
    analysisPage.start();
  };

  analysisPage.onComplete = () => {
    reportPage.load(newCheckPage.getDisabledRuleCodes());
    router.show('report');
  };

  // --- Элементы экранов Гостя и Правил ---
  const viewGuestLogin = document.getElementById('view-guest-login');
  const viewNewCheck = document.getElementById('view-new-check');
  const viewRulesCatalog = document.getElementById('view-rules-catalog');
  const viewRuleDetail = document.getElementById('view-rule-detail');

  const navRulesBtn = document.getElementById('nav-rules');
  const navNewCheckBtn = document.getElementById('nav-new-check');
  const ruleBackBtn = document.getElementById('rule-detail-back-btn');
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
      if (viewGuestLogin) viewGuestLogin.classList.remove('hidden');
      if (guestLoginBtn) guestLoginBtn.style.display = 'block';
      document.getElementById('user-dropdown-wrapper')?.classList.add('hidden');
      document.getElementById('projects-dropdown-wrapper')?.classList.add('hidden');
    } else {
      const onFlowPage = router.current === 'analysis' || router.current === 'report';
      if (onFlowPage) {
        router.show(router.current);
      } else if (viewNewCheck) {
        viewNewCheck.classList.remove('hidden');
      }
      if (navNewCheckBtn && !onFlowPage) navNewCheckBtn.classList.add('active');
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

  // 3. Навигация в Каталог правил и Детали правила (SEC-002)
  if (navRulesBtn) {
    navRulesBtn.addEventListener('click', (e) => {
      e.preventDefault();
      if (!auth.isLoggedIn) return;
      document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
      document.querySelectorAll('.nav-link').forEach(el => el.classList.remove('active'));

      navRulesBtn.classList.add('active');
      if (viewRulesCatalog) viewRulesCatalog.classList.remove('hidden');
    });
  }

  document.querySelectorAll('.view-rule-btn').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();
      document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
      if (viewRuleDetail) viewRuleDetail.classList.remove('hidden');
    });
  });

  // «Подробнее» у правил: настройки проверки рисуются после загрузки,
  // поэтому слушаем клики на всей странице, а не на отдельных ссылках
  const openRuleDetail = (e) => {
    e?.preventDefault();
    document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
    document.querySelectorAll('.nav-link').forEach(el => el.classList.remove('active'));
    if (navRulesBtn) navRulesBtn.classList.add('active');
    if (viewRuleDetail) viewRuleDetail.classList.remove('hidden');
  };

  viewNewCheck?.addEventListener('click', (e) => {
    if (!e.target.closest('.rule-item .text-btn')) return;
    openRuleDetail(e);
  });
  detailPage.onRuleLink = openRuleDetail;

  if (ruleBackBtn) {
    ruleBackBtn.addEventListener('click', (e) => {
      e.preventDefault();
      document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
      if (viewRulesCatalog) viewRulesCatalog.classList.remove('hidden');
    });
  }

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