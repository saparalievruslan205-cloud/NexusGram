# NexusGram WebPush → FCM Stateless Relay

Минимальный open-source релей без базы данных и без логов, который связывает официальный **Telegram WebPush (`token_type = 10`)** с высокоприоритетным **Google FCM (`priority: HIGH`)**.

## Зачем он нужен (ColorOS / HyperOS / OriginOS)

На китайских прошивках (например, ColorOS 17 CN) системный фризер (`OplusHansManager` + `OAppNetControlService`) через 3–5 секунд после сворачивания замораживает любые приложения, которых нет во встроенном белом списке `sys_hans_hardcoded_app_type_list.xml`, и принудительно закрывает все их TCP-сокеты (`DestroyAllSocket`), а алармы переносит на +72 часа.

Единственный системный сигнал, который мгновенно размораживает приложение (как Gmail, WhatsApp и официальный Telegram), — это высокоприоритетный broadcast Google FCM (`com.google.android.c2dm.intent.RECEIVE`).

## Безопасность и сквозное шифрование (Zero-Knowledge E2EE)

1. На устройстве локально генерируется пара ключей **ECDH P-256** и 16-байтный секрет **`auth`**. Приватный ключ **никогда не покидает телефон**.
2. Клиент передаёт Telegram (`account.registerDevice`, `token_type = 10`) только публичный ключ `p256dh`, `auth` и URL релея.
3. Когда приходит сообщение, **сервер Telegram сам шифрует уведомление** (`aesgcm` / `aes128gcm`) ключом телефона ещё до отправки на релей.
4. Релей не имеет базы данных, ничего не логирует и физически **не может прочитать текст сообщения, отправителя, чат или Telegram ID** — он слепо пересылает шифртекст в FCM.
5. В режиме **«Только пробуждение» (`?mode=wake`)** релей вообще отбрасывает шифртекст и отправляет в Google FCM пустой сигнал `{"nexus_wp":"1","mode":"wake"}` — после пробуждения приложение напрямую забирает сообщения у Telegram по MTProto.
6. Любой пользователь может отключить FCM WebPush или поднять собственный экземпляр этого релея и указать его URL в **Настройки Nexus → Приватность и уведомления → Сервер WebPush-релея**.

---

## Пошаговая настройка за 5 минут (Бесплатно)

### Шаг 1. Создай проект Firebase (1 раз)
1. Открой [Firebase Console](https://console.firebase.google.com/) и создай бесплатный проект (Spark plan — **\$0**, без привязки карты; Google Analytics можно отключить).
2. Нажми **Add app → Android**, укажи package name:
   - `tw.nekomimi.nekogram.beta`
3. Скачай **`google-services.json`** и положи его локально в:
   - `TMessagesProj_App/google-services.json` *(файл уже в `.gitignore`, в Git не попадёт)*.
4. В Firebase Console открой **Project Settings → Service accounts → Generate new private key** (скачается JSON с полями `project_id`, `client_email`, `private_key`).

### Шаг 2. Задеплой релей (выбери Cloudflare Workers или Vercel)

#### Вариант 1: Cloudflare Workers (рекомендуется — бесплатно до 100 000 пушей/день)
```bash
cd push-relay/cloudflare-worker
npx wrangler login
npx wrangler secret put FIREBASE_PROJECT_ID
npx wrangler secret put FIREBASE_CLIENT_EMAIL
npx wrangler secret put FIREBASE_PRIVATE_KEY
npx wrangler deploy
```
После деплоя ты получишь URL вида `https://nexusgram-webpush-relay.<user>.workers.dev`.
Проверка: `curl https://nexusgram-webpush-relay.<user>.workers.dev/health` → `{"ok":true,"stateless":true,"e2ee":true}`.

#### Вариант 2: Vercel
1. Задеплой папку `push-relay/vercel` на Vercel.
2. В настройках проекта добавь переменные окружения `FIREBASE_PROJECT_ID`, `FIREBASE_CLIENT_EMAIL`, `FIREBASE_PRIVATE_KEY`.

### Шаг 3. Подключи URL релея к сборке NexusGram
Добавь строку в локальный `local.properties` (не коммитится в Git):
```properties
nexusWebPushRelayUrl=https://nexusgram-webpush-relay.<user>.workers.dev
```
(Или просто введи этот URL прямо в приложении: **Настройки Nexus → Приватность и уведомления → Сервер WebPush-релея**.)

### Шаг 4. Собери release APK и проверь на телефоне
1. Собери release APK по регламенту `PRO_RELEASE.md`.
2. На ColorOS / HyperOS убедись, что для `tw.nekomimi.nekogram.beta` включён **Автозапуск** (нужно, чтобы `OplusAppStartupManager` пропускал `com.google.android.c2dm.intent.RECEIVE` даже если приложение выгружено из памяти).
3. В **Настройки Nexus → Приватность и уведомления** статус **«Статус FCM WebPush»** станет **`Активен (E2EE через FCM)`**.
