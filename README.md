# Gecko Touch CMS — Android Player 0.5.3

Android-клиент комплекса **Gecko Touch CMS**. Серверная часть остаётся на Cloud; этот репозиторий содержит Android Player.

## Архитектура 0.5.3
- Kotlin + Android WebView.
- WebView открывает `SERVER_URL/player` напрямую.
- Встроенный HTTP-прокси и перехват медиазапросов отсутствуют.
- RuTube и другие внешние видеохостинги загружаются штатными механизмами WebView.
- Сохранены настройки адреса сервера, PIN, полноэкранный режим и автозапуск.
- Локальный медиакеш и автономный режим не реализованы.

## Сборка через GitHub Actions
1. Загрузите содержимое репозитория в GitHub.
2. Откройте Actions → Build Gecko Touch CMS Player.
3. Запустите workflow вручную или отправьте commit в main.
4. Скачайте artifact `Gecko-Touch-CMS-Player-apk`.

## Первое подключение
При первом запуске введите адрес сервера, например `http://192.168.1.10:3000` (без `/player`) и PIN из 4–8 цифр. Приложение откроет `http(s)://адрес/player`.

## Ограничения
Поддержка конкретного MKV зависит от кодека и возможностей Android-панели. Файлы `.mkv` передаются в Media3/ExoPlayer, а RuTube и другой потоковый контент остаются в WebView.

Package ID сохранён: `ru.expertds.player`.


## Версия 0.5.3

- Восстановлена поддержка сторонних cookies для встроенных видеоплееров (в том числе RuTube).
- Добавлена нативная обработка ссылок `.mkv` через AndroidX Media3/ExoPlayer. Остальные HTML5-видео и iframe-потоки продолжают отображаться в WebView.
- Добавлена передача cookies сервера в запросы Media3, если они присутствуют.

Важно: воспроизведение MKV зависит от кодеков, установленных в прошивке панели. Media3 поддерживает контейнер Matroska, но не может гарантировать декодирование любого кодека на любом устройстве.


Version 0.5.3: uploaded HTML5 video elements are routed to Media3 (MP4/MKV and other supported direct-file formats); stream/iframe items remain in WebView.
