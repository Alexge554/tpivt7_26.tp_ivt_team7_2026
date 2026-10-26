import { Locator, Page } from '@playwright/test';
import { RegisterPayload } from '../../shared/test-data';
import { LoginPage } from './login-page';

/** Форма «Создание аккаунта» в модальном окне */
export class RegisterPage {
  readonly view: Locator;
  readonly login: Locator;
  readonly password: Locator;
  readonly passwordConfirm: Locator;
  readonly submitButton: Locator;
  // Сообщение «Аккаунт успешно создан!»: auth.js показывает его через alert и
  // переводит на форму входа, сам пользователь при этом не авторизуется.
  readonly successAlert: string;
  // TODO: уточнить селектор сообщения об ошибке после подключения бэкенда: сейчас в auth.js
  // inline-блоков ошибок нет (отказ показывается через alert), поэтому селектор предположительный
  readonly errorMessage: Locator;
  private readonly toRegisterButton: Locator;

  constructor(private readonly page: Page, private readonly loginPage: LoginPage) {
    this.view = page.locator('#view-register');
    this.login = page.locator('#reg-user');
    this.password = page.locator('#reg-pass');
    this.passwordConfirm = page.locator('#reg-pass-confirm');
    this.submitButton = page.locator('#form-register button[type="submit"]');
    this.successAlert = 'Аккаунт успешно создан!';
    // Сузили до области формы регистрации, чтобы не поймать элемент других видов модалки
    this.errorMessage = this.view.locator('.error, .error-message, .form-error');
    this.toRegisterButton = page.locator('#to-register-btn');
  }

  /** Открыть окно и перейти на форму регистрации */
  async open(): Promise<void> {
    await this.loginPage.open();
    await this.toRegisterButton.click();
  }

  async fill(payload: Partial<RegisterPayload>): Promise<void> {
    if (payload.login !== undefined) await this.login.fill(payload.login);
    if (payload.password !== undefined) await this.password.fill(payload.password);
    if (payload.passwordConfirm !== undefined) await this.passwordConfirm.fill(payload.passwordConfirm);
  }

  async submit(): Promise<void> {
    await this.submitButton.click();
  }

  async register(payload: RegisterPayload): Promise<void> {
    await this.fill(payload);
    await this.submit();
  }

  /** Сработала нативная валидация обязательного поля (атрибут required) */
  async isEmptyInvalid(field: Locator): Promise<boolean> {
    return field.evaluate((el) => (el as HTMLInputElement).validity.valueMissing);
  }

  /**
   * Отправляет форму и возвращает текст нативного alert (диалога).
   * В auth.js исход показывается только через alert, DOM-блока ошибок нет.
   * Обработчик dialog с accept() регистрируем ДО клика: нативный alert блокирует главный
   * поток страницы, поэтому закрывать диалог нужно сразу в момент его появления, иначе
   * click() внутри submit() зависнет на взаимной блокировке.
   */
  async registerAndCatchDialog(payload: RegisterPayload): Promise<string> {
    let message = '';
    this.page.once('dialog', (dialog) => {
      message = dialog.message();
      void dialog.accept();
    });
    await this.register(payload);
    return message;
  }
}
