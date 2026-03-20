# Keycloak + Telegram Authentication

Авторизация через Telegram-бота с верификацией номера телефона, интегрированная в Keycloak как custom authenticator SPI.

## Архитектура

```
┌────────────────┐      ┌─────────────────────┐      ┌──────────────┐
│   Keycloak     │─────▶│  Telegram Auth       │◀────▶│ Telegram Bot │
│   (port 8080)  │      │  Service (port 8000) │      │  (aiogram)   │
└───────┬────────┘      └──────────┬────────────┘      └──────────────┘
        │                          │
   ┌────▼─────┐              ┌─────▼─────┐
   │PostgreSQL│              │   Redis    │
   └──────────┘              └───────────┘
```

### Компоненты

| Компонент | Описание |
|---|---|
| **keycloak-telegram-spi** | Java SPI — custom Keycloak authenticator. Генерирует сессию, отображает QR-код и ссылку на бота, принимает результат авторизации. |
| **telegram-auth-service** | Python (FastAPI + aiogram). REST API для управления сессиями + Telegram-бот для взаимодействия с пользователем. |
| **Redis** | Хранение состояний сессий авторизации (TTL 5 минут). |
| **PostgreSQL** | БД Keycloak. |

### Поток авторизации

1. Пользователь выбирает «Войти через Telegram» в Keycloak
2. SPI-аутентификатор создаёт сессию в auth-сервисе и показывает страницу с QR-кодом и ссылкой `t.me/BotName?start=auth_{token}`
3. Пользователь открывает бота в Telegram
4. Бот показывает сообщение и кнопку «Подтвердить вход»
5. Пользователь подтверждает → бот запрашивает номер телефона
6. Пользователь делится номером → бот обновляет статус сессии в Redis
7. Страница в браузере (polling каждые 2 сек) обнаруживает `status=completed` и отправляет форму
8. Keycloak SPI получает данные из auth-сервиса, создаёт/обновляет пользователя, завершает аутентификацию

## Быстрый старт

### 1. Создайте Telegram-бота

1. Откройте [@BotFather](https://t.me/BotFather) в Telegram
2. `/newbot` → задайте имя и username (например, `GenocidePortalBot`)
3. Скопируйте токен

### 2. Настройте окружение

```bash
cp .env.example .env
# Вставьте токен бота в .env
```

### 3. Запустите сервисы

```bash
docker compose up --build -d
```

Первый запуск займёт несколько минут (сборка Java SPI через Maven).

### 4. Настройте Keycloak

Автоматически:

```bash
./setup-keycloak.sh
```

Скрипт создаст realm `genocide-portal`, клиент `portal-app`, authentication flow с Telegram-аутентификатором и привяжет его к browser flow.

### 5. Проверьте

Откройте в браузере:
```
http://localhost:8080/realms/genocide-portal/protocol/openid-connect/auth?client_id=portal-app&redirect_uri=http://localhost:8080&response_type=code&scope=openid
```

Должна отобразиться страница с QR-кодом и ссылкой на Telegram-бота.

Admin console: http://localhost:8080/admin (admin / admin)

## Ручная настройка Keycloak (альтернатива скрипту)

1. Откройте [Admin Console](http://localhost:8080/admin) (admin / admin)
2. Создайте новый realm: `genocide-portal`
3. **Authentication** → **Create flow**:
   - Alias: `telegram-browser`
   - Type: `basic-flow`
4. В созданном flow добавьте execution:
   - Provider: `Telegram Authentication`
   - Requirement: `REQUIRED`
5. Нажмите на шестерёнку (⚙) у execution и настройте:
   - Auth Service URL (Internal): `http://telegram-auth-service:8000`
   - Auth Service URL (External): `http://localhost:8000`
   - Telegram Bot Username: `<ваш_bot_username>`
6. **Authentication** → **Bindings** → Browser flow: `telegram-browser`
7. Создайте клиент **Clients** → **Create**:
   - Client ID: `portal-app`
   - Valid redirect URIs: `http://localhost:3000/*`

## Конфигурация

### Переменные окружения (telegram-auth-service)

| Переменная | Описание | По умолчанию |
|---|---|---|
| `TELEGRAM_BOT_TOKEN` | Токен Telegram-бота | — (обязательно) |
| `REDIS_URL` | URL подключения к Redis | `redis://redis:6379` |
| `CORS_ORIGINS` | Разрешённые CORS-origins (через запятую) | `http://localhost:8080` |

### Параметры SPI-аутентификатора (в Keycloak admin)

| Параметр | Описание | По умолчанию |
|---|---|---|
| `authServiceUrl` | Внутренний URL auth-сервиса (Docker-сеть) | `http://telegram-auth-service:8000` |
| `authServiceExternalUrl` | Внешний URL auth-сервиса (для браузера) | `http://localhost:8001` |
| `botUsername` | Username Telegram-бота (без @) | `GenocidePortalBot` |

## Структура проекта

```
├── docker-compose.yml
├── .env.example
├── setup-keycloak.sh
├── keycloak/
│   └── Dockerfile                 # Multi-stage: Maven build SPI → Keycloak image
├── keycloak-telegram-spi/
│   ├── pom.xml
│   └── src/main/
│       ├── java/.../telegram/
│       │   ├── TelegramAuthenticator.java
│       │   └── TelegramAuthenticatorFactory.java
│       └── resources/
│           ├── META-INF/services/
│           │   └── org.keycloak.authentication.AuthenticatorFactory
│           └── theme-resources/templates/
│               └── telegram-login.ftl
└── telegram-auth-service/
    ├── Dockerfile
    ├── requirements.txt
    └── app/
        ├── main.py          # FastAPI app с lifespan (Redis + Bot)
        ├── config.py         # Pydantic settings
        ├── bot.py            # Telegram-бот (aiogram 3, long-polling)
        ├── routes.py         # REST API: создание и проверка сессий
        └── redis_client.py   # Async Redis client
```
