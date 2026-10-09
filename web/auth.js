// Модуль аутентификации и состояния гостя
const Auth = {
  isLoggedIn: false,
  currentUser: null,

  init() {
    this.bindEvents();
    this.updateUI();
  },

  bindEvents() {
    const guestLoginBtn = document.getElementById('guest-login-btn');
    const logoutBtn = document.getElementById('logout-btn');
    const mobLogoutBtn = document.getElementById('mob-logout-btn');
    const modalOverlay = document.getElementById('modal-overlay');
    const closeModalBtn = document.getElementById('close-modal-btn');
    const bannerLoginLink = document.getElementById('banner-login-link');

    if (guestLoginBtn) guestLoginBtn.addEventListener('click', () => this.openModal());
    if (bannerLoginLink) bannerLoginLink.addEventListener('click', (e) => { 
      e.preventDefault(); 
      this.openModal(); 
    });
    
    if (closeModalBtn) closeModalBtn.addEventListener('click', () => this.closeModal());
    if (modalOverlay) {
      modalOverlay.addEventListener('click', (e) => {
        if (e.target === modalOverlay) this.closeModal();
      });
    }

    if (logoutBtn) logoutBtn.addEventListener('click', () => this.logout());
    if (mobLogoutBtn) mobLogoutBtn.addEventListener('click', () => this.logout());

    document.getElementById('to-register-btn')?.addEventListener('click', () => this.switchAuthView('register'));
    document.getElementById('to-forgot-btn')?.addEventListener('click', () => this.switchAuthView('forgot'));
    document.getElementById('to-login-from-reg')?.addEventListener('click', () => this.switchAuthView('login'));
    document.getElementById('to-login-from-forgot')?.addEventListener('click', () => this.switchAuthView('login'));
    document.getElementById('to-login-from-step2')?.addEventListener('click', () => this.switchAuthView('login'));

    document.getElementById('form-login')?.addEventListener('submit', (e) => {
      e.preventDefault();
      const login = document.getElementById('login-user').value.trim();
      this.login(login || 'alex_dev');
      this.closeModal();
    });

    document.getElementById('form-register')?.addEventListener('submit', (e) => {
      e.preventDefault();
      const pass = document.getElementById('reg-pass').value;
      const confirmPass = document.getElementById('reg-pass-confirm').value;

      if (pass !== confirmPass) {
        alert('Пароли не совпадают!');
        return;
      }

      alert('Аккаунт успешно создан!');
      this.switchAuthView('login');
    });

    document.getElementById('form-forgot-step1')?.addEventListener('submit', (e) => {
      e.preventDefault();
      document.getElementById('form-forgot-step1').classList.add('hidden');
      document.getElementById('form-forgot-step2').classList.remove('hidden');
    });

    document.getElementById('form-forgot-step2')?.addEventListener('submit', (e) => {
      e.preventDefault();
      alert('Успешный вход по временному паролю!');
      const login = document.getElementById('forgot-user').value.trim();
      this.login(login || 'alex_dev');
      this.closeModal();
    });

    const userBtn = document.getElementById('user-dropdown-btn');
    const userMenu = document.getElementById('user-dropdown');
    if (userBtn) {
      userBtn.addEventListener('click', (e) => {
        e.stopPropagation();
        userMenu?.classList.toggle('hidden');
      });
    }

    document.addEventListener('click', () => {
      userMenu?.classList.add('hidden');
    });
  },

  openModal() {
    this.switchAuthView('login');
    document.getElementById('modal-overlay')?.classList.remove('hidden');
  },

  closeModal() {
    document.getElementById('modal-overlay')?.classList.add('hidden');
  },

  switchAuthView(targetView) {
    const views = {
      login: document.getElementById('view-login'),
      register: document.getElementById('view-register'),
      forgot: document.getElementById('view-forgot')
    };
    Object.values(views).forEach(v => v?.classList.add('hidden'));
    views[targetView]?.classList.remove('hidden');

    if (targetView === 'forgot') {
      document.getElementById('form-forgot-step1')?.classList.remove('hidden');
      document.getElementById('form-forgot-step2')?.classList.add('hidden');
    }
  },

  login(username) {
    this.isLoggedIn = true;
    this.currentUser = username;
    this.updateUI();
  },

  logout() {
    this.isLoggedIn = false;
    this.currentUser = null;
    this.updateUI();
    // При выходе возвращаем на главную
    if (window.showPage) window.showPage('newCheck');
  },

  updateUI() {
    const guestBtn = document.getElementById('guest-login-btn');
    const userWrapper = document.getElementById('user-dropdown-wrapper');
    const projectsWrapper = document.getElementById('projects-dropdown-wrapper');
    const guestBanner = document.getElementById('guest-banner');
    const projectSelectCard = document.getElementById('project-select-card');
    const userGithubLogin = document.getElementById('user-github-login');
    const mobGhLogin = document.getElementById('mob-gh-login');
    const startCheckBtn = document.getElementById('start-check-btn');
    const noFilesHint = document.getElementById('no-files-hint');

    if (this.isLoggedIn) {
      guestBtn?.classList.add('hidden');
      userWrapper?.classList.remove('hidden');
      projectsWrapper?.classList.remove('hidden');
      guestBanner?.classList.add('hidden');
      projectSelectCard?.classList.remove('hidden');
      if (userGithubLogin) userGithubLogin.textContent = this.currentUser;
      if (mobGhLogin) mobGhLogin.textContent = this.currentUser;

      if (startCheckBtn) {
        startCheckBtn.textContent = 'Запустить проверку';
      }
      if (noFilesHint) {
        noFilesHint.textContent = 'Добавьте файлы, чтобы запустить проверку';
      }
    } else {
      guestBtn?.classList.remove('hidden');
      userWrapper?.classList.add('hidden');
      projectsWrapper?.classList.add('hidden');
      guestBanner?.classList.remove('hidden');
      projectSelectCard?.classList.add('hidden');

      if (startCheckBtn) {
        startCheckBtn.textContent = 'Войти и запустить проверку';
        startCheckBtn.disabled = false;
      }
      if (noFilesHint) {
        noFilesHint.textContent = 'Войдите и добавьте файлы, чтобы запустить проверку';
      }
    }
  }
};

document.addEventListener('DOMContentLoaded', () => Auth.init());