# Core

Backend авторевьюера кода.

Стек: Java, Spring Boot, Maven.

## Запуск

Команды выполняются из папки core.

Windows PowerShell:

```powershell
.\mvnw.cmd spring-boot:run
```

Git Bash / Linux / macOS:

```bash
./mvnw spring-boot:run
```

## Проверка запуска

GET http://localhost:8080/health

Ожидаемый ответ:

```json
{"status":"ok"}
```