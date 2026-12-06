# Стенд в Cloud.ru и CD

Схема: push в `master` → успешные проверки CI → сборка backend/frontend → запуск контейнеров и smoke-проверка HTTP/HTTPS → публикация этих образов в GHCR → обновление ВМ каждые две минуты. Рабочие ветки и PR также проходят проверки запуска, публикация выполняется только из `master`. Изменения вносятся обычным процессом команды, например в ветках `feature/cd` и `feature/https`, с последующим PR.

Стенд: Nginx/frontend на порту 80 → Java 21/backend → PostgreSQL 16. Backend и БД доступны только внутри сети Docker. Данные БД хранятся в volume, логи контейнеров ограничены по размеру. Исходники проверенных файлов (для кода в карточке замечания и исправлений) лежат в volume `analysis_sources` и удаляются backend через 7 дней после проверки. Это отдельная база: локальный том PostgreSQL 15 нельзя подключать к PostgreSQL 16 без миграции.

## 1. Опубликовать первую версию

1. Отправьте рабочую ветку в оба репозитория и проведите её через принятый в команде процесс CI и PR. После слияния файлы CD должны оказаться в `master` [GitHub-зеркала](https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026).
2. В GitHub → Actions → CI дождитесь успешного `Deployment smoke and publish images`. Перед публикацией job поднимает PostgreSQL и оба собранных образа, проверяет HTTP/HTTPS, API, конфигурацию frontend и OAuth-редирект. Реальный вход через GitHub проверяется отдельно на ВМ с настоящими данными OAuth.
3. В профиле владельца GitHub → Packages проверьте наличие **обоих** пакетов: `tpivt7_26.tp_ivt_team7_2026-backend` и `tpivt7_26.tp_ivt_team7_2026-frontend`. Они могут оставаться приватными: на ВМ настройте авторизацию в GHCR по шагу 3.
4. GitHub-зеркало приватное. Для скачивания исходников на ВМ понадобится отдельный доступ к репозиторию; делать исходники публичными не требуется.

Используется встроенный `GITHUB_TOKEN` с правом `packages: write`; отдельный PAT в Actions Secrets не нужен. Публикуются теги `latest` и полный SHA коммита. [Документация GitHub](https://docs.github.com/en/packages/managing-github-packages-using-github-actions-workflows/publishing-and-installing-a-package-with-github-actions).

## 2. Подготовить ВМ

Подойдёт Ubuntu 24.04 x86_64, 2 vCPU / 4 ГБ RAM, 20–40 ГБ SSD. Нужен публичный IP. Разрешите в группе безопасности входящий TCP 80 для посетителей, TCP 22 с вашего публичного IP для настройки и исходящий трафик, включая DNS, HTTP и HTTPS. Публичного IP одной ВМ достаточно для доступа в интернет; отдельный SNAT-шлюз для этой схемы не требуется. [Сеть Cloud.ru](https://cloud.ru/docs/virtual-machines/ug/topics/guides__bind-public-ip).

Если ВМ уже создана, войдите в неё по SSH или через консоль Cloud.ru и выполните:

```bash
sudo apt update
sudo apt install -y docker.io docker-compose-v2 git curl python3 cron
sudo systemctl enable --now docker cron
sudo docker version
sudo docker compose version
```

Если Docker уже установлен и работает, повторять установку не нужно. Установите файлы стенда:

```bash
git clone --depth 1 --branch master https://github.com/Alexge554/tpivt7_26.tp_ivt_team7_2026.git ~/autoreview
sudo bash ~/autoreview/deploy/install.sh
```

Для приватного репозитория `git clone` запросит имя пользователя GitHub и пароль: в качестве пароля введите personal access token, а не пароль аккаунта. Подойдёт fine-grained token с доступом только к этому репозиторию и правом Contents: Read-only. Не добавляйте токен в URL команды, файлы проекта или чат. Если исходники уже скопированы на ВМ, клонировать их повторно не нужно. [Токены GitHub](https://docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens).

`install.sh` проверит Docker, скопирует файлы в `/opt/autoreview`, создаст `.env` с правами 600 и подготовит расписание. При повторном запуске существующий `.env` сохраняется. Приложение и расписание включаются отдельно после настройки окружения.

Для **новой** ВМ можно использовать [cloud-init.yaml](cloud-init.yaml) в форме создания Cloud.ru. Замените `REPLACE_WITH_YOUR_SSH_PUBLIC_KEY` публичной частью SSH-ключа. Пользователь в шаблоне — `deploy`. Скрипт установит Docker и инструменты; затем войдите на ВМ, скачайте исходники с авторизацией и выполните `install.sh`, как описано выше. Приватный SSH-ключ, GitHub-токен, пароль БД и OAuth Secret в cloud-init не передаются. [Создание ВМ Cloud.ru](https://cloud.ru/docs/virtual-machines/ug/topics/guides__create-vm).

## 3. Настроить OAuth и окружение

Для скачивания приватных образов войдите в GHCR **от root**, поскольку деплой и cron используют Docker от root:

```bash
sudo docker login ghcr.io -u Alexge554
```

В запросе Password введите personal access token **classic** с правом `read:packages` от аккаунта, которому доступны пакеты. Для реестра нужен отдельный тип токена: fine-grained token для клонирования исходников не поддерживает GitHub Packages. Не отправляйте токен в чат. Если вы сознательно сделали оба пакета публичными, авторизация для скачивания не нужна. [Авторизация GHCR](https://docs.github.com/en/packages/working-with-a-github-packages-registry/working-with-the-container-registry).

Создайте отдельное GitHub OAuth App для стенда: GitHub → Settings → Developer settings → OAuth Apps → New OAuth App.

| Поле | Значение, где `VM_IP` — публичный IP ВМ |
|---|---|
| Homepage URL | `http://VM_IP` |
| Authorization callback URL | `http://VM_IP/login/oauth2/code/github` |

На ВМ откройте файл:

```bash
sudo nano /opt/autoreview/.env
```

Заполните `PUBLIC_URL=http://VM_IP` без завершающего `/`, случайный пароль БД, Client ID и Client Secret OAuth App. Оставьте `IMAGE_TAG=latest`. Для генерации пароля можно использовать `openssl rand -hex 24`. Если пароль содержит `$`, заключите значение в одинарные кавычки в `.env`, чтобы Compose не интерполировал его. Файл с секретами в Git не добавляется. Чтобы включить проверки с помощью LLM, добавьте `LLM_PROVIDER=deepseek` и `LLM_API_KEY=<ключ DeepSeek>` (необязательно: `LLM_MODEL`, `LLM_MAX_REQUESTS`) и пересоздайте backend; без ключа LLM выключена.

OAuth App нужно для входа. GitHub App для доступа к репозиториям — отдельная интеграция; при необходимости настройте её по [инструкции backend](../core/docs/pull-requests.md).

При первом запуске стенд использует HTTP и `SESSION_COOKIE_SECURE=false`. После первого запуска включите HTTPS по инструкции ниже.

## HTTPS на публичном IPv4

Домен покупать не требуется: Let's Encrypt выдаёт сертификаты на публичные IP через профиль `shortlived`. Сертификат действует около шести дней. Используется актуальный официальный образ Certbot с поддержкой IP; автоматическое продление проверяется каждые шесть часов. [Инструкция Let's Encrypt](https://letsencrypt.org/2026/03/11/shorter-certs-certbot).

1. В группе безопасности ВМ разрешите входящий TCP 443 от `0.0.0.0/0`. Оставьте TCP 80: он нужен для проверки и продления сертификата.
2. Обновите исходники и установите новые файлы. Если `git pull` запросит пароль, используйте токен доступа к исходникам:

```bash
git -C ~/autoreview pull --ff-only origin master
sudo bash ~/autoreview/deploy/install.sh
sudo bash /opt/autoreview/enable-https.sh 87.242.103.210
```

Замените IP, если у вашей ВМ другой адрес. Скрипт использует webroot: HTTP-проверка проходит через Nginx. Сначала выполняется пробная выдача staging, затем выпускается доверенный сертификат. Согласие с условиями Let's Encrypt передаётся через `--agree-tos`, учётная запись создаётся без email. Данные сертификата хранятся только на ВМ в `/opt/autoreview/letsencrypt`; в репозиторий они не добавляются.

После выдачи скрипт сохранит прежние `.env` и Nginx, установит `PUBLIC_URL=https://<IP>` и `SESSION_COOKIE_SECURE=true`, включит TLS и проверит HTTPS с проверкой доверия сертификату. При ошибке переключения восстановит прежние настройки приложения. Для применения настроек контейнеры backend и frontend пересоздаются: возможен короткий перерыв.

3. В настройках GitHub OAuth App установите:

| Поле | Значение |
|---|---|
| Homepage URL | `https://87.242.103.210` |
| Redirect URI | `https://87.242.103.210/login/oauth2/code/github` |

4. Откройте `https://87.242.103.210` и проверьте вход. HTTP перенаправляет посетителей на HTTPS; пути ACME и проверка готовности `/healthz` остаются на HTTP. Проверка `/healthz` возвращает публичную конфигурацию backend без данных пользователя.
5. Проверьте продление сертификата:

```bash
sudo bash /opt/autoreview/renew-certificate.sh --dry-run
sudo cat /etc/cron.d/autoreview-certificate
```

Prod-сертификат не заменяется при `--dry-run`. После продления Nginx перечитывает сертификат. Расписание пишет в `/var/log/autoreview-deploy.log`; используется общий lock с CD, чтобы обновление контейнеров и сертификата не пересекались. Обычный `install.sh` сохраняет HTTPS, если существует маркер `/opt/autoreview/.https-enabled`.

Локальные каталоги сертификатов, резервные копии `.env` и сам `.env` содержат секреты и не предназначены для передачи в чат или Git.

## 4. Запустить и включить CD

```bash
sudo bash /opt/autoreview/pull.sh
sudo docker compose --project-directory /opt/autoreview -f /opt/autoreview/compose.yml ps
curl -fsS http://127.0.0.1/api/v1/config
```

Откройте `http://VM_IP` в браузере и проверьте вход через GitHub. API доступен через общий адрес сайта, локальная разработка использует `localhost:8080`.

После успешного первого запуска включите автообновление:

```bash
sudo install -m 0644 /opt/autoreview/autoreview.cron /etc/cron.d/autoreview
sudo systemctl enable --now cron
```

Для готовности проверяется `/api/v1/config`. `/health` может возвращать 503, пока очередь и сервис типов не развёрнуты. Успешный CD подтверждает запуск текущего приложения, но не готовность ещё не реализованных функций анализатора.

Для проверки автоматического обновления после следующего успешного CI в `master` дождитесь обновления и сравните SHA контейнера с коммитом CI:

```bash
sudo docker inspect --format '{{index .Config.Labels "org.opencontainers.image.revision"}}' \
  "$(sudo docker compose --project-directory /opt/autoreview -f /opt/autoreview/compose.yml ps -q backend)"
```

## Обновления и диагностика

Cron проверяет образы каждые две минуты. Скачивание и запуск занимают дополнительное время. Если загрузка не удалась или SHA backend/frontend различаются, запущенные контейнеры сохраняются и следующая проверка повторяет попытку. `flock` запрещает одновременные деплои. Ошибка старта новой версии видна в логе; автоматического отката нет. При пересоздании возможен короткий перерыв.

```bash
sudo tail -n 100 /var/log/autoreview-deploy.log
sudo docker compose --project-directory /opt/autoreview -f /opt/autoreview/compose.yml logs --tail=100
sudo cat /etc/cron.d/autoreview
```

Если GHCR возвращает `denied`/`unauthorized`, проверьте `sudo docker login`, срок действия токена и доступ к обоим пакетам. Если не открывается сайт — публичный IP и TCP 80 в группе безопасности. Если GitHub отвергает вход — callback URL, Client ID/Secret и `PUBLIC_URL`.

Cron обновляет **образы**. Изменения Compose, Nginx и скриптов устанавливаются отдельно после проверки. Для ручной установки из `~/autoreview`:

```bash
git -C ~/autoreview pull --ff-only origin master
sudo bash ~/autoreview/deploy/install.sh
sudo bash /opt/autoreview/pull.sh
```

Если исходники находятся в другой папке, используйте её путь для `git pull` и запуска `deploy/install.sh`. `.env` при этом не перезаписывается.

Volume сохраняет данные при обновлениях и обычном `down`; **не выполняйте `down -v`**, если база нужна. Смена пароля в `.env` не меняет пароль уже созданной БД.

Для фиксации версии или ручного отката установите `IMAGE_TAG=<полный SHA успешного коммита>` в `/opt/autoreview/.env` и запустите `pull.sh`. Cron сохранит выбранную версию. Для возврата автообновления установите `IMAGE_TAG=latest`. Flyway-миграции не откатываются вместе с образом: перед откатом проверьте совместимость схемы и сделайте резервную копию БД. Старые помеченные образы скрипт не удаляет; следите за свободным местом на диске.
