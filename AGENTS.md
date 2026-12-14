# AGENTS.md

Личные финансы (lazy-ledger): учёт счетов, операций и категорий, импорт CSV, месячный бюджет и отчёт. Разработка по SDD: сначала спецификация, потом код и тесты.

## Структура

- `specs/`: источник истины. `00-overview.md`, модули `01..08-*.md`, контракт `api/openapi.yaml`, схема БД `db/schema.md`, матрица `traceability.md`.
- `backend/`: Java 21, Spring Boot 3.3, Spring Data JPA, Flyway, Postgres 16, JWT (HS256), Argon2id.
- `frontend/`: Vite, React 18, TypeScript, MUI 6, TanStack Table, Recharts, openapi-fetch.
- `docker-compose.yml`: `db` (5432), `backend` (8080), `frontend` через nginx (3000, прокси `/api`).

## Порядок работы

1. Изменение поведения начинается со спецификации: требование и критерии приёмки (`Given / when / then`) в `specs/0N-*.md`, затем `openapi.yaml`, при необходимости `db/schema.md`.
2. Затем код и тесты. ID требования указывается в `@DisplayName("IMP-004: ...")` (бэкенд) или в `describe('UI-005: ...')` (фронтенд).
3. В `specs/traceability.md` обновить строку требования и статус (`спека`, `реализовано`, `проверено`).

Спецификации, интерфейс и сообщения об ошибках пишутся по-русски.

## Команды

Локального Java нет, бэкенд собирается и тестируется в Docker. Монтируется корень репозитория, потому что контрактный тест читает `specs/api/openapi.yaml`:

```bash
docker run --rm -v "$PWD":/repo -v lazy-ledger-m2:/root/.m2 \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal -e TESTCONTAINERS_RYUK_DISABLED=true \
  -w /repo/backend maven:3.9-eclipse-temurin-21 mvn -B test
```

Для этой команды нужен доступ к Docker и сети (в песочнице: разрешения `all`). Отдельный тест: добавить `-Dtest=ИмяКласса`.

Фронтенд (из `frontend/`):

```bash
npm run gen:api   # типы из specs/api/openapi.yaml в src/api/schema.d.ts (файл в .gitignore)
npm run dev       # dev-сервер Vite
npm test          # Vitest
npm run build     # gen:api + tsc -b + vite build
```

Весь стек: `docker compose up --build`, остановка с очисткой: `docker compose down -v`.
Проверка контракта: `npx @redocly/cli lint specs/api/openapi.yaml`.

## Соглашения API

- Суммы строками с двумя знаками (`"-180.00"`), месяц `YYYY-MM`, даты `YYYY-MM-DD`. Валюта одна, RUB.
- Ошибки в формате RFC 7807 (`application/problem+json`) с полями `code`, `errors[]`; для импорта ещё `totalErrors`, `importErrors`.
- Регистрация возвращает пользователя без токена; вход возвращает `accessToken`.
- Данные строго изолированы по пользователю: чужой ресурс даёт 404, а не 403.
- В `openapi.yaml` не использовать `allOf` для схем ответов: контрактный тест проверяет лишние поля строго, и `allOf` с ним несовместим. Поля повторяются явно. Любое новое поле в ответе сначала добавляется в схему.

## Соглашения кода

- Бэкенд: схема БД меняется только миграциями Flyway (`ddl-auto=validate`); тесты наследуют `IntegrationTestBase` (один контейнер Postgres на прогон).
- Фронтенд: запросы идут через `api` из `src/api/client.ts`, результат оборачивается в `unwrap`; ошибки показываются через `ApiError` и `useNotify`. Суммы форматируются `formatMoney` (ru-RU, ₽), даты `formatDate`.
- Тесты фронтенда подменяют глобальный `fetch` (`mockApi` в `src/test/utils.tsx`) и рендерят через `renderApp`. Подписи интерфейса и aria-label русские, тесты ищут элементы по ним.
- Новые цвета брать из темы MUI, а не жёстко: интерфейс поддерживает светлую и тёмную тему (UI-008).

## Известные особенности

- В Node 26 глобальный `localStorage` перекрывает jsdom и не работает; `src/test/setup.ts` подменяет его хранилищем в памяти. Если в тесте нужен другой `localStorage`, не вызывайте `vi.unstubAllGlobals()`, он сбросит эту подмену.
- jsdom не имеет `matchMedia` и `ResizeObserver`: `ResizeObserver` подменён в setup, `matchMedia` подставляйте в тесте сами.
- `ImportPerformanceTest` (50 000 строк за 10 с) чувствителен к нагрузке на машину: обычно около 6 с, при сильной загрузке может превысить лимит. Перед выводом о регрессии перезапустите его отдельно.
- `MockHttpServletResponse.getContentAsString()` без UTF-8 даёт искажённую кириллицу; в тестах, где нужен текст ответа, передавайте `StandardCharsets.UTF_8`.

## Git

Коммиты небольшие, сообщение краткое; в коммит попадает только то, что относится к задаче. Без явной просьбы не выполнять `git push`.
