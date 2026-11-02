// Переключение страниц: в каждый момент видна одна зарегистрированная страница
class Router {
  constructor() {
    this.pages = {};
    this.current = null;
  }

  register(name, page) {
    this.pages[name] = page;
  }

  show(name) {
    Object.values(this.pages).forEach(page => page.hide());
    this.pages[name]?.show();
    this.current = name;
    window.scrollTo(0, 0);
  }
}
