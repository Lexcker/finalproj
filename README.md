Микросервисная система на чистой Java (`com.sun.net.httpserver.HttpServer`), запускаемая через Docker Compose с хранением данных в PostgreSQL.

## Архитектура

Система состоит из четырёх контейнеров в единой сети Docker:

- **`catalog-service` (порт `8081`)** — сервис каталога товаров (например, «Кофе», «Сэндвич») с отдачей данных в формате JSON (`GET /items`).
- **`order-service` (порт `8082`)** — сервис заказов: запрашивает данные о товаре у `catalog-service`, вычисляет итоговую стоимость, сохраняет заказ в PostgreSQL и отправляет уведомление в `notification-service` (`POST /orders`, `GET /orders`).
- **`notification-service` (порт `8083`)** — сервис приёма и хранения уведомлений о созданных заказах (`POST /notifications`, `GET /notifications`).
- **`postgres` (`postgres:16`, порт `5432`)** — база данных PostgreSQL с подключённым volume `db_data` для сохранения заказов при перезапуске контейнеров.

## Структура проекта

```text
finalproj/
├── CatalogService/
│   ├── Dockerfile
│   └── Main.java
├── NotificationService/
│   ├── Dockerfile
│   └── Main.java
├── OrderService/
│   ├── Dockerfile
│   └── Main.java
├── docker-compose.yml
└── README.md
```

## Запуск проекта

### 1. Клонирование репозитория

```bash
git clone https://github.com/Lexcker/finalproj.git
cd finalproj
```

### 2. Сборка и запуск контейнеров

```bash
docker compose up -d --build
```

Проверка статуса запущенных контейнеров:

```bash
docker compose ps
```

### 3. Проверка работы через `curl`

Получить список товаров из каталога:

```bash
curl -s http://localhost:8081/items
```

Создать заказ (например, 2 шт. товара с `id: 1`):

```bash
curl -s -X POST http://localhost:8082/orders \
  -H "Content-Type: application/json" \
  -d '{"itemId":1,"quantity":2}'
```

Посмотреть список сохранённых заказов из PostgreSQL:

```bash
curl -s http://localhost:8082/orders
```

Посмотреть полученные уведомления:

```bash
curl -s http://localhost:8083/notifications
```

### 4. Проверка сохранения данных после перезапуска

```bash
docker compose restart && sleep 3 && curl -s http://localhost:8082/orders
```

### 5. Остановка контейнеров

```bash
docker compose down
```

