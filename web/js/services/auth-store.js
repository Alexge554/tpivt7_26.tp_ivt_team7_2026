// Состояние авторизации. Хранит только данные и сообщает подписчикам об изменениях;
// как это отобразить, решают сами компоненты и страницы.
class AuthStore {
  constructor() {
    this.isLoggedIn = false;
    this.currentUser = null;
    this.listeners = [];
  }

  // listener(authStore) вызывается при каждом входе и выходе
  subscribe(listener) {
    this.listeners.push(listener);
  }

  notify() {
    this.listeners.forEach(listener => listener(this));
  }

  login(username) {
    this.isLoggedIn = true;
    this.currentUser = username;
    this.notify();
  }

  logout() {
    this.isLoggedIn = false;
    this.currentUser = null;
    this.notify();
  }
}
