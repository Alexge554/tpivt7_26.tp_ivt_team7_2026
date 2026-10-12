// Точка входа: создаёт сервисы, компоненты и страницы и связывает их между собой
document.addEventListener('DOMContentLoaded', () => {
  const router = new Router();
  const auth = new AuthStore();

  // Компоненты
  const authModal = new AuthModal(auth);
  new Header(router, auth, authModal);

  // Страницы (Page Objects)
  const newCheckPage = new NewCheckPage(auth, authModal);
  const analysisPage = new AnalysisPage(router);
  const detailPage = new DetailPage(router);
  const reportPage = new ReportPage(router, detailPage);

  router.register('newCheck', newCheckPage);
  router.register('analysis', analysisPage);
  router.register('report', reportPage);
  router.register('detail', detailPage);

  // Сценарий: Новая проверка → Анализ → Отчёт → Замечание
  newCheckPage.onStartCheck = () => {
    router.show('analysis');
    analysisPage.start();
  };

  analysisPage.onComplete = () => {
    reportPage.load(newCheckPage.getDisabledRuleCodes());
    router.show('report');
  };

  // Первая отрисовка в состоянии гостя
  auth.notify();
});
// --- Логика для Гостя и Правил ---
document.addEventListener('DOMContentLoaded', () => {
  // Элементы страниц
  const viewGuestLogin = document.getElementById('view-guest-login');
  const viewNewCheck = document.getElementById('view-new-check');
  const viewRulesCatalog = document.getElementById('view-rules-catalog');
  const viewRuleDetail = document.getElementById('view-rule-detail');
  
  // Кнопки навигации
  const navRulesBtn = document.getElementById('nav-rules');
  const navNewCheckBtn = document.getElementById('nav-new-check');
  const ruleBackBtn = document.getElementById('rule-detail-back-btn');
  const guestLoginBtn = document.getElementById('guest-login-btn'); // Кнопка в шапке
  const mainGithubBtn = document.getElementById('main-github-login-btn'); // Кнопка на гостевом экране
  
  // Модальное окно
  const modalOverlay = document.getElementById('modal-overlay');
  const closeModalBtn = document.getElementById('close-modal-btn');
  const formLogin = document.getElementById('form-login');

  let isAuth = false;
  
  // 1. Управление состоянием интерфейса
  function applyAuthState() {
    document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
    document.querySelectorAll('.nav-link').forEach(el => el.classList.remove('active'));
    
    if (!isAuth) {
      if (viewGuestLogin) viewGuestLogin.classList.remove('hidden');
      if (guestLoginBtn) guestLoginBtn.style.display = 'block';
      document.getElementById('user-dropdown-wrapper')?.classList.add('hidden');
    } else {
      if (viewNewCheck) viewNewCheck.classList.remove('hidden');
      if (navNewCheckBtn) navNewCheckBtn.classList.add('active');
      if (guestLoginBtn) guestLoginBtn.style.display = 'none';
      document.getElementById('user-dropdown-wrapper')?.classList.remove('hidden');
    }
  }

  // 2. Логика Модального окна
  const openModalHandler = (e) => {
    e.preventDefault();
    if (modalOverlay) {
      modalOverlay.classList.remove('hidden');
      // Убеждаемся, что форма входа видима
      document.getElementById('view-login')?.classList.remove('hidden');
      document.getElementById('view-register')?.classList.add('hidden');
      document.getElementById('view-forgot')?.classList.add('hidden');
    }
  };

  const closeModalHandler = () => {
    if (modalOverlay) modalOverlay.classList.add('hidden');
  };

  // Открытие модалки по кнопкам "Войти"
  if (guestLoginBtn) guestLoginBtn.addEventListener('click', openModalHandler);
  if (mainGithubBtn) mainGithubBtn.addEventListener('click', openModalHandler);
  // Кнопка запуска проверки тоже должна требовать вход, если не авторизован
  const startCheckBtn = document.getElementById('start-check-btn');
  if (startCheckBtn) {
    startCheckBtn.addEventListener('click', (e) => {
      if (!isAuth) {
        e.preventDefault();
        e.stopPropagation(); // Останавливаем старую логику запуска
        openModalHandler(e);
      }
    });
  }

  // Закрытие модалки
  if (closeModalBtn) closeModalBtn.addEventListener('click', closeModalHandler);
  if (modalOverlay) {
    modalOverlay.addEventListener('click', (e) => {
      if (e.target === modalOverlay) closeModalHandler();
    });
  }

  // Вход только после сабмита формы в модалке!
  if (formLogin) {
    formLogin.addEventListener('submit', (e) => {
      e.preventDefault();
      isAuth = true;
      closeModalHandler();
      applyAuthState();
    });
  }

  // Переключение экранов внутри модалки (Вход -> Регистрация -> Сброс)
  const switchModalView = (targetId) => {
    ['view-login', 'view-register', 'view-forgot'].forEach(id => {
      document.getElementById(id)?.classList.add('hidden');
    });
    document.getElementById(targetId)?.classList.remove('hidden');
  };
  
  document.getElementById('to-register-btn')?.addEventListener('click', () => switchModalView('view-register'));
  document.getElementById('to-forgot-btn')?.addEventListener('click', () => switchModalView('view-forgot'));
  document.getElementById('to-login-from-reg')?.addEventListener('click', () => switchModalView('view-login'));
  document.getElementById('to-login-from-forgot')?.addEventListener('click', () => switchModalView('view-login'));
  document.getElementById('to-login-from-step2')?.addEventListener('click', () => switchModalView('view-login'));


  // 3. Навигация в Каталог правил
  if (navRulesBtn) {
    navRulesBtn.addEventListener('click', (e) => {
      e.preventDefault();
      if (!isAuth) return; 
      document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
      document.querySelectorAll('.nav-link').forEach(el => el.classList.remove('active'));
      
      navRulesBtn.classList.add('active');
      if (viewRulesCatalog) viewRulesCatalog.classList.remove('hidden');
    });
  }

  // 4. Переход из Каталога в Детали правила (SEC-002)
  document.querySelectorAll('.view-rule-btn').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();
      document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
      if (viewRuleDetail) viewRuleDetail.classList.remove('hidden');
    });
  });

  // Кнопки "Подробнее" в аккордеонах на главной странице тоже ведут в детали
  document.querySelectorAll('#view-new-check .rule-item .text-btn').forEach(btn => {
    btn.addEventListener('click', (e) => {
      e.preventDefault();
      document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
      document.querySelectorAll('.nav-link').forEach(el => el.classList.remove('active'));
      if (navRulesBtn) navRulesBtn.classList.add('active');
      if (viewRuleDetail) viewRuleDetail.classList.remove('hidden');
    });
  });

  // 5. Возврат со страницы деталей правила
  if (ruleBackBtn) {
    ruleBackBtn.addEventListener('click', (e) => {
      e.preventDefault();
      document.querySelectorAll('.page-view').forEach(el => el.classList.add('hidden'));
      if (viewRulesCatalog) viewRulesCatalog.classList.remove('hidden');
    });
  }
// 6. Выход из аккаунта
  const logoutBtn = document.getElementById('logout-btn');
  const mobLogoutBtn = document.getElementById('mob-logout-btn'); // Для мобильного меню

  const logoutHandler = (e) => {
    e.preventDefault();
    isAuth = false;
    
    // Скрываем выпадающее меню профиля
    const userDropdown = document.getElementById('user-dropdown');
    if (userDropdown) userDropdown.classList.add('hidden');

    // Очищаем формы внутри модального окна
    const loginForm = document.getElementById('form-login');
    const registerForm = document.getElementById('form-register');
    const forgotForm1 = document.getElementById('form-forgot-step1');
    const forgotForm2 = document.getElementById('form-forgot-step2');
    
    if (loginForm) loginForm.reset();
    if (registerForm) registerForm.reset();
    if (forgotForm1) forgotForm1.reset();
    if (forgotForm2) forgotForm2.reset();
    
    // Возвращаем модальное окно на стартовый вид (Вход) на случай, если юзер вышел из другой вкладки
    ['view-login', 'view-register', 'view-forgot'].forEach(id => {
      document.getElementById(id)?.classList.add('hidden');
    });
    document.getElementById('view-login')?.classList.remove('hidden');

    // Применяем состояние гостя (возврат на главный экран гостя)
    applyAuthState();
  };

  if (logoutBtn) logoutBtn.addEventListener('click', logoutHandler);
  if (mobLogoutBtn) mobLogoutBtn.addEventListener('click', logoutHandler);
  // Запуск при старте
  setTimeout(applyAuthState, 50);
});