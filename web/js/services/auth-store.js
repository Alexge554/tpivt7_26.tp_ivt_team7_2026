// Состояние авторизации. Хранит данные сессии, синхронизируется с бэкендом
// и уведомляет подписчиков (Header, NewCheckPage и др.) об изменениях.
class AuthStore {
  constructor() {
    this.isLoggedIn = false;
    this.currentUser = null;
    this.userProfile = null;
    this.listeners = [];
  }

  // listener(authStore) вызывается при каждом входе и выходе
  subscribe(listener) {
    this.listeners.push(listener);
  }

  notify() {
    this.listeners.forEach(listener => listener(this));
  }

  // Проверяет активную сессию на Spring Boot бэкенде (через сессионную cookie)
  async checkSession() {
    if (typeof Api === 'undefined' || !Api.getCurrentUser) return false;
    const profile = await Api.getCurrentUser();
    if (profile) {
      const loginName = profile.login || profile.githubLogin || profile.username || profile.name || 'github-user';
      this.userProfile = profile;
      this.login(loginName);
      await Api.fetchCsrfToken();
      return true;
    }
    return false;
  }

  login(username, profile = null) {
    this.isLoggedIn = true;
    this.currentUser = username;
    if (profile) this.userProfile = profile;
    this.notify();
  }

  async logout() {
    if (typeof Api !== 'undefined' && Api.logoutFromBackend) {
      await Api.logoutFromBackend();
    }
    this.isLoggedIn = false;
    this.currentUser = null;
    this.userProfile = null;
    this.notify();
  }
}