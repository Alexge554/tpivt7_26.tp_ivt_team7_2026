// Базовый Page Object: страница — корневой элемент + её элементы и действия.
// Каждая страница приложения наследуется от этого класса.
class BasePage {
  constructor(rootId) {
    this.root = Dom.byId(rootId);
  }

  // Элемент страницы по id
  $(id) {
    return Dom.byId(id);
  }

  show() {
    this.root?.classList.remove('hidden');
  }

  hide() {
    this.root?.classList.add('hidden');
  }
}
