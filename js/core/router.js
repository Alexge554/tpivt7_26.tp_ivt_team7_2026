// Переключение страниц: в каждый момент видна одна зарегистрированная страница
class Router {
  constructor() {
    this.pages = {};
  }

  register(name, page) {
    this.pages[name] = page;
  }

  show(name) {
    Object.values(this.pages).forEach(page => page.hide());
    this.pages[name]?.show();
    window.scrollTo(0, 0);
  }
}
