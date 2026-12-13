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
    this.projectsBtn = Dom.byId('projects-dropdown-btn');
    this.projectsMenu = Dom.byId('projects-dropdown');
    this.projectsList = Dom.byId('header-projects-list');
    this.addProjectBtn = Dom.byId('add-project-btn');
    this.userWrapper = Dom.byId('user-dropdown-wrapper');
    this.userLogin = Dom.byId('user-github-login');
    this.logoutBtn = Dom.byId('logout-btn');

    // Задаётся в app.js: открыть «Новую проверку» с формой создания проекта
    this.onAddProject = () => {};

    this.mobileMenuBtn = Dom.byId('mobile-menu-btn');
    this.mobileDrawer = Dom.byId('mobile-drawer');
    this.mobNavNew = Dom.byId('mob-nav-new');
    this.mobProjectsSection = Dom.byId('mob-projects-section');
    this.mobProjectsList = Dom.byId('mob-projects-list');
    this.mobUserInfo = Dom.byId('mob-user-info');
    this.mobLogin = Dom.byId('mob-gh-login');
    this.mobLogoutBtn = Dom.byId('mob-logout-btn');

    this.bindEvents();
    this.auth.subscribe(() => this.render());
  }

  bindEvents() {
    this.navNewCheck?.addEventListener('click', () => {
      if (this.requireLogin()) this.router.show('newCheck');
    });
    this.logo?.addEventListener('click', () => {
      if (this.auth.isLoggedIn) this.router.show('newCheck');
    });
    this.guestLoginBtn?.addEventListener('click', () => this.authModal.open());

    this.mobileMenuBtn?.addEventListener('click', () => this.toggleMobileMenu());
    this.mobNavNew?.addEventListener('click', () => {
      if (this.requireLogin()) this.router.show('newCheck');
      this.closeMobileMenu();
    });

    this.projectsBtn?.addEventListener('click', (e) => {
      e.stopPropagation();
      this.projectsMenu?.classList.toggle('hidden');
    });
    this.addProjectBtn?.addEventListener('click', (e) => {
      e.preventDefault();
      e.stopPropagation();
      this.projectsMenu?.classList.add('hidden');
      if (!this.requireLogin()) return;
      this.onAddProject();
    });
    this.mobProjectsList?.addEventListener('click', (event) => {
      if (event.target.closest('.project-item, .project-settings-link')) this.closeMobileMenu();
    });
    document.addEventListener('click', () => this.projectsMenu?.classList.add('hidden'));
  }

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

  logout() {
    this.auth.logout();
    this.router.show('newCheck');
  }

  renderProjects(projects, message = 'Проектов пока нет') {
    const rows = projects.map(project => {
      const lastCheck = project.last_analysis_at
        ? `последняя проверка ${Format.dateTime(project.last_analysis_at)}`
        : 'проверок ещё не было';
      const href = project.last_analysis_id
        ? ReportRoute.href(project.last_analysis_id)
        : `/?project=${encodeURIComponent(project.id)}`;
      // «Настройки» — страница проекта с подавленными замечаниями
      return `<div class="project-item-row">
        <a class="dropdown-item project-item" href="${Dom.escapeHtml(href)}">
          <strong>${Dom.escapeHtml(project.name)}</strong>
          <small>${lastCheck}</small>
        </a>
        <a class="project-settings-link" href="${Dom.escapeHtml(ProjectRoute.href(project.id))}" aria-label="Настройки проекта ${Dom.escapeHtml(project.name)}">Настройки</a>
      </div>`;
    }).join('');

    const content = rows || `<div class="dropdown-item">${Dom.escapeHtml(message)}</div>`;
    this.projectsList.innerHTML = content;
    this.mobProjectsList.innerHTML = content;
  }

  render() {
    const loggedIn = this.auth.isLoggedIn;
    this.guestLoginBtn?.classList.toggle('hidden', loggedIn);
    this.userWrapper?.classList.toggle('hidden', !loggedIn);
    this.projectsWrapper?.classList.toggle('hidden', !loggedIn);
    this.mobProjectsSection.classList.toggle('hidden', !loggedIn);
    this.mobUserInfo?.classList.toggle('hidden', !loggedIn);
    this.mobLogoutBtn?.classList.toggle('hidden', !loggedIn);

    if (loggedIn) {
      if (this.userLogin) this.userLogin.textContent = this.auth.currentUser;
      if (this.mobLogin) this.mobLogin.textContent = this.auth.currentUser;
    } else {
      this.projectsMenu?.classList.add('hidden');
      this.renderProjects([]);
    }
  }
}
