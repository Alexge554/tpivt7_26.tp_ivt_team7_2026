// Компонент: шапка — логотип, навигация, меню проектов и профиля, мобильное меню
class Header {
  constructor(router, authStore, authModal) {
    this.router = router;
    this.auth = authStore;
    this.authModal = authModal;

    this.logo = Dom.byId('logo-btn');
    this.navNewCheck = Dom.byId('nav-new-check');
    this.guestLoginBtn = Dom.byId('guest-login-btn');
    this.projectsWrapper = Dom.byId('projects-dropdown-wrapper');
    this.userWrapper = Dom.byId('user-dropdown-wrapper');
    this.userDropdownBtn = Dom.byId('user-dropdown-btn');
    this.userDropdown = Dom.byId('user-dropdown');
    this.userLogin = Dom.byId('user-github-login');
    this.logoutBtn = Dom.byId('logout-btn');

    this.mobileMenuBtn = Dom.byId('mobile-menu-btn');
    this.mobileDrawer = Dom.byId('mobile-drawer');
    this.mobNavNew = Dom.byId('mob-nav-new');
    this.mobLogin = Dom.byId('mob-gh-login');
    this.mobLogoutBtn = Dom.byId('mob-logout-btn');

    this.bindEvents();
    this.auth.subscribe(() => this.render());
  }

  bindEvents() {
    // «Новая проверка» доступна только после входа: гостя отправляем на GitHub OAuth
    this.navNewCheck?.addEventListener('click', () => {
      if (this.requireLogin()) this.router.show('newCheck');
    });
    // Логотип — возврат на главную; гостю она уже показана, редирект не нужен
    this.logo?.addEventListener('click', () => {
      if (this.auth.isLoggedIn) this.router.show('newCheck');
    });
    this.guestLoginBtn?.addEventListener('click', () => this.authModal.open());

    this.mobileMenuBtn?.addEventListener('click', () => this.toggleMobileMenu());
    this.mobNavNew?.addEventListener('click', () => {
      if (this.requireLogin()) this.router.show('newCheck');
      this.closeMobileMenu();
    });

    this.userDropdownBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.userDropdown?.classList.toggle('hidden');
    });
    document.addEventListener('click', () => this.closeUserMenu());

    this.logoutBtn?.addEventListener('click', () => this.logout());
    this.mobLogoutBtn?.addEventListener('click', () => this.logout());
  }

  // --- Действия ---
  requireLogin() {
    if (this.auth.isLoggedIn) return true;
    this.authModal.open();
    return false;
  }

  toggleMobileMenu() {
    this.mobileDrawer?.classList.toggle('hidden');
  }

  closeMobileMenu() {
    this.mobileDrawer?.classList.add('hidden');
  }

  closeUserMenu() {
    this.userDropdown?.classList.add('hidden');
  }

  logout() {
    this.auth.logout();
    // При выходе возвращаем на главную
    this.router.show('newCheck');
  }

  // --- Отрисовка по состоянию авторизации ---
  render() {
    const loggedIn = this.auth.isLoggedIn;
    this.guestLoginBtn?.classList.toggle('hidden', loggedIn);
    this.userWrapper?.classList.toggle('hidden', !loggedIn);
    this.projectsWrapper?.classList.toggle('hidden', !loggedIn);

    if (loggedIn) {
      if (this.userLogin) this.userLogin.textContent = this.auth.currentUser;
      if (this.mobLogin) this.mobLogin.textContent = this.auth.currentUser;
    }
  }
}
