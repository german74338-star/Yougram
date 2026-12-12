# Yougram Cloud: фото-баннеры и копия настроек

## Состав архива

```
client/            — положить поверх корня проекта (папка app/ совпадает с твоей)
  app/src/main/java/app/yougram/
    core/cloud/YougramCloud.kt                    НОВЫЙ  — HTTP-клиент сервера
    core/cloud/CloudLocals.kt                     НОВЫЙ  — CompositionLocal'ы
    core/settings/SettingsBackup.kt               НОВЫЙ  — экспорт/импорт настроек в zip
    core/ui/component/PhotoBannerImage.kt         НОВЫЙ  — показ фото-баннера
    feature/badge/data/PhotoBannerRepository.kt   НОВЫЙ  — загрузка/кэш фото-баннеров
    feature/settings/general/BackupSection.kt     НОВЫЙ  — блок «Резервная копия настроек»
    feature/badge/data/YougramBanner.kt           ИЗМЕНЁН — флаг «баннер — фото» (узор = 14)
    core/di/AppContainer.kt                       ИЗМЕНЁН — cloud + photoBanners
    MainActivity.kt                               ИЗМЕНЁН — провайдеры CompositionLocal
    feature/profile/ui/ProfileScreen.kt           ИЗМЕНЁН — показ фото в профиле
    feature/settings/appearance/BannerScreen.kt   ИЗМЕНЁН — кнопки «Своё фото» / «Убрать фото»
    feature/settings/general/DataStorageScreen.kt ИЗМЕНЁН — BackupSection() в «Данные и память»
changes.patch      — те же правки изменённых файлов в виде diff (если не хочешь заменять файлы целиком)
cloudflare-worker/ — сервер
```

Изменённые файлы сделаны из твоей версии от 08–10.12.2026. Если ты их с тех пор правил,
не заменяй, а примени `changes.patch` (`git apply changes.patch` из корня проекта).

## 1. Cloudflare

1. Зарегистрируйся на dash.cloudflare.com.
2. Включи R2 (Storage & Databases → R2). Для активации Cloudflare может попросить привязать карту,
   бесплатный лимит при этом остаётся бесплатным.
3. На компьютере нужен Node.js 18+. В папке `cloudflare-worker`:
   ```
   npx wrangler login
   npx wrangler r2 bucket create yougram
   npx wrangler deploy
   ```
   После deploy будет адрес вида `https://yougram-cloud.<твой-ник>.workers.dev`.
4. (Желательно) Свой домен: добавь домен в Cloudflare, затем Workers & Pages → yougram-cloud →
   Settings → Domains & Routes → Add → Custom domain, например `cloud.yougram.app`.
   Адреса *.workers.dev в некоторых странах блокируются.
5. Проверка: `curl https://<адрес>/banner/1` должен вернуть `{"error":"no banner"}`.

## 2. Клиент

1. Скопируй `client/app` поверх своего `app` (или примени `changes.patch` и добавь новые файлы).
2. В `core/cloud/YougramCloud.kt` впиши адрес воркера в `BASE_URL` (без слеша в конце).
3. Собери. Новых зависимостей нет (HttpURLConnection, org.json).

## Как это работает

- Баннер: «Внешний вид → Баннер → Своё фото». Фото режется до 3:1, сжимается до <600 КБ
  и уходит на `PUT /banner`. В bio пишется флаг (поле узора = 14) — так другие клиенты знают,
  что фото есть, и качают его с `GET /banner/<id>` (с ETag, перепроверка раз в 10 минут).
  Значок Yougram должен быть включён, иначе bio не публикуется (как и раньше).
  Старые версии клиента вместо фото покажут градиент той же палитры с полосками.
- Настройки: «Данные и память → Резервная копия настроек». В файл/из файла и на сервер/с сервера.
  После восстановления приложение перезапускается.

## Важно: без авторизации

Сервер верит заголовку `X-User-Id`. Зная чужой id, можно заменить/удалить чужой баннер и
скачать/перезаписать чужую копию настроек. Поэтому в копию НЕ входят заметки к сообщениям,
скрытые чаты и автоответы (список `PREFS` в SettingsBackup.kt) — только оформление и поведение
клиента. Аккаунты, токены, PIN и база TDLib не входят никогда.
