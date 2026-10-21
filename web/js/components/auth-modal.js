// Компонент: модальное окно авторизации (вход, регистрация, сброс пароля)
class AuthModal {
  constructor(authStore) {
    this.auth = authStore;

    this.overlay = Dom.byId('modal-overlay');
    this.closeBtn = Dom.byId('close-modal-btn');
    this.views = {
      login: Dom.byId('view-login'),
      register: Dom.byId('view-register'),
      forgot: Dom.byId('view-forgot')
    };
    this.forms = {
      login: Dom.byId('form-login'),
      register: Dom.byId('form-register'),
      forgotStep1: Dom.byId('form-forgot-step1'),
      forgotStep2: Dom.byId('form-forgot-step2')
    };

    this.bindEvents();
  }

  bindEvents() {
    this.closeBtn?.addEventListener('click', () => this.close());
    this.overlay?.addEventListener('click', (e) => {
      if (e.target === this.overlay) this.close();
    });

    Dom.byId('to-register-btn')?.addEventListener('click', () => this.switchView('register'));
    Dom.byId('to-forgot-btn')?.addEventListener('click', () => this.switchView('forgot'));
    Dom.byId('to-login-from-reg')?.addEventListener('click', () => this.switchView('login'));
    Dom.byId('to-login-from-forgot')?.addEventListener('click', () => this.switchView('login'));
    Dom.byId('to-login-from-step2')?.addEventListener('click', () => this.switchView('login'));

    this.forms.login?.addEventListener('submit', (e) => {
      e.preventDefault();
      this.submitLogin();
    });
    this.forms.register?.addEventListener('submit', (e) => {
      e.preventDefault();
      this.submitRegister();
    });
    this.forms.forgotStep1?.addEventListener('submit', (e) => {
      e.preventDefault();
      this.showForgotStep(2);
    });
    this.forms.forgotStep2?.addEventListener('submit', (e) => {
      e.preventDefault();
      this.submitTempPassword();
    });
  }

  // --- Действия ---
  open() {
    this.switchView('login');
    this.overlay?.classList.remove('hidden');
  }

  close() {
    this.overlay?.classList.add('hidden');
  }

  switchView(targetView) {
    Object.values(this.views).forEach(v => v?.classList.add('hidden'));
    this.views[targetView]?.classList.remove('hidden');
    if (targetView === 'forgot') this.showForgotStep(1);
  }

  showForgotStep(step) {
    this.forms.forgotStep1?.classList.toggle('hidden', step !== 1);
    this.forms.forgotStep2?.classList.toggle('hidden', step !== 2);
  }

  submitLogin() {
    const login = Dom.byId('login-user').value.trim();
    this.auth.login(login || 'alex_dev');
    this.close();
  }

  submitRegister() {
    const pass = Dom.byId('reg-pass').value;
    const confirmPass = Dom.byId('reg-pass-confirm').value;

    if (pass !== confirmPass) {
      alert('Пароли не совпадают!');
      return;
    }

    alert('Аккаунт успешно создан!');
    this.switchView('login');
  }

  submitTempPassword() {
    alert('Успешный вход по временному паролю!');
    const login = Dom.byId('forgot-user').value.trim();
    this.auth.login(login || 'alex_dev');
    this.close();
  }
}
