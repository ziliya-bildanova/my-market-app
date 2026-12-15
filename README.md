# Витрина интернет-магазина и сервис платежей

Проект Java 21 / Spring Boot 4 / WebFlux. Maven-мультипроект: `market-app` (порт 8080), `payment-service` (порт 8081). Каталог и корзина хранятся в H2 через R2DBC, Redis кеширует карточки и страницы каталога на 2 минуты. HTTP-клиент и реактивный интерфейс сервера **генерируются при сборке** из [`openapi/payments.yaml`](openapi/payments.yaml); сгенерированные файлы не редактируются и не коммитятся.

## Запуск

Нужны Java 21, Docker и Maven Wrapper. Из корня репозитория:

```bash
./mvnw clean package
docker run -d --name market-redis -p 6379:6379 redis:7-alpine
```

Затем в **двух отдельных терминалах** из корня репозитория:

```bash
# Терминал 1 — платежи; данные сохраняются в ./data/payments.bin
java -jar payment-service/target/payment-service-0.0.1-SNAPSHOT.jar
```

```bash
# Терминал 2 — витрина
java -jar market-app/target/my-market-app-0.0.1-SNAPSHOT.jar
```

Откройте <http://localhost:8080>. Баланс: <http://localhost:8081/api/payments/balance>. Начальный баланс — 100000 рублей (только при первом запуске с пустым хранилищем). Для остановки Redis: `docker stop market-redis`.

Если нужно запустить **контейнеры без Compose**, соберите образы для каждого модуля и объедините их в сеть:

```bash
docker network create market-network
docker volume create market-payment-data
docker build --build-arg MODULE=payment-service -t market-payment-service .
docker build --build-arg MODULE=market-app -t market-app .
docker run -d --name redis --network market-network redis:7-alpine
docker run -d --name payment-service --network market-network -p 8081:8081 \
  -e PAYMENT_STORAGE_FILE=/app/data/payments.bin -v market-payment-data:/app/data market-payment-service
docker run -d --name market-app --network market-network -p 8080:8080 \
  -e REDIS_HOST=redis -e PAYMENT_BASE_URL=http://payment-service:8081 market-app
```

Здесь `MODULE` выбирает собираемый JAR, а адрес `payment-service` доступен витрине по имени контейнера внутри `market-network`. Для остановки: `docker rm -f market-app payment-service redis` и `docker network rm market-network` (том платежей сохраняется).

Или запустите всё через Compose:

```bash
docker compose up --build
```

Импорт CSV: `/items/import` (UTF-8, `;`, поддерживаются кавычки, максимум 5 МБ и 1000 товаров). Поиск, сортировка и размеры страниц 2, 5, 10, 20, 50, 100 сохраняются. После импорта страницы каталога в Redis инвалидируются. Если Redis недоступен, данные загружаются напрямую из БД. При недоступности платежей или недостаточном балансе кнопка покупки отключается и показывается сообщение. Перед оформлением покупки баланс снова проверяется при платеже. Суммы передаются в целых рублях.

Сервис платежей сохраняет баланс и ключи подтверждённых списаний в `PAYMENT_STORAGE_FILE` (по умолчанию `./data/payments.bin`). Compose хранит файл в томе `payment-data`, поэтому перезапуск платежного контейнера не обнуляет баланс. Повторный запрос с тем же ключом и суммой не списывает средства повторно. HTTP **402** — недостаточно средств, **409** — ключ уже использован с другой суммой. H2 витрины остаётся в памяти и сбрасывается при перезапуске основного приложения; поэтому Redis-ключи имеют отдельное пространство на каждый запуск витрины.

Если ответ оплаты потерян, магазин сохраняет снимок исходной корзины и ключ попытки в H2. Пока результат неизвестен, корзина предлагает «Уточнить оплату» вместо новой покупки. `GET /api/payments/{key}` проверяет статус; если платёж не найден, магазин повторяет запрос **с тем же ключом и суммой**, а не списывает новую сумму изменённой корзины. При подтверждении оплаты заказ создаётся по исходному снимку, добавленные позже единицы остаются в корзине. Перезапуск только платежного сервиса не теряет подтверждённые списания. Для промышленного сценария следует также сделать хранилище попыток витрины персистентным и предусмотреть восстановление/компенсацию после перезапуска витрины.

## Тесты

```bash
./mvnw test
```

Интеграционный тест Redis использует Testcontainers и автоматически запускает Redis при доступном Docker; без Docker этот тест пропускается. Остальные тесты не требуют внешних сервисов. Тесты Spring переиспользуют контексты; платежный сервис проверяется через WebTestClient, магазин — через WebTestClient, StepVerifier и мок границ интеграции.
