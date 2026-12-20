# Матрица трассировки

Связывает требования из спецификаций с эндпоинтами и автоматическими тестами. Колонка «Тест» это план: имя тестового класса (бэкенд, JUnit + Testcontainers) или файла (фронтенд, Vitest + Testing Library). При реализации класс должен содержать тест на каждый критерий приёмки; ID требования указывается в аннотации `@DisplayName("IMP-004: ...")` или в названии теста.

Статусы: `спека` (описано, не реализовано), `реализовано`, `проверено` (тесты зелёные).

## Бэкенд

| ID | Требование | Эндпоинт | Тест | Статус |
|---|---|---|---|---|
| AUTH-001 | Регистрация | `POST /auth/register` | `AuthApiTest` | проверено |
| AUTH-002 | Вход, JWT | `POST /auth/login` | `AuthApiTest` | проверено |
| AUTH-003 | Защита эндпоинтов | все, кроме auth | `SecurityTest` | проверено |
| AUTH-004 | Текущий пользователь | `GET /auth/me` | `AuthApiTest` | проверено |
| AUTH-005 | Изоляция данных | все ресурсы | `TenantIsolationTest`, `SharedAccountContourTest` | проверено |
| ACC-001 | Создание счёта | `POST /accounts` | `AccountApiTest`, `SharedAccountInvitationTest` | проверено |
| ACC-002 | Список счетов | `GET /accounts` | `AccountApiTest`, `SharedAccountInvitationTest` | проверено |
| ACC-003 | Переименование | `PATCH /accounts/{id}` | `AccountApiTest`, `SharedAccountInvitationTest` | проверено |
| ACC-004 | Удаление счёта и каскад переводов | `DELETE /accounts/{id}` | `AccountApiTest`, `AccountDeleteTransferTest`, `SharedAccountInvitationTest` | проверено |
| ACC-005 | Приглашение на общий счёт | `POST /accounts/{id}/invitations` | `SharedAccountInvitationTest` | проверено |
| ACC-006 | Входящие приглашения | `GET /invitations` | `SharedAccountInvitationTest` | проверено |
| ACC-007 | Принятие и отклонение | `POST /invitations/{id}/accept`, `POST /invitations/{id}/decline` | `SharedAccountInvitationTest` | проверено |
| ACC-008 | Отмена приглашения | `DELETE /accounts/{id}/invitations/{invitationId}` | `SharedAccountInvitationTest` | проверено |
| ACC-009 | Выход из общего счёта | `POST /accounts/{id}/leave` | `SharedAccountInvitationTest` | проверено |
| CAT-001 | Создание категории | `POST /categories` | `CategoryApiTest`, `SharedAccountContourTest` | проверено |
| CAT-002 | Список категорий | `GET /categories` | `CategoryApiTest`, `SharedAccountContourTest` | проверено |
| CAT-003 | Переименование категории | `PATCH /categories/{id}` | `CategoryApiTest`, `SharedAccountContourTest` | проверено |
| CAT-004 | Удаление категории, каскады | `DELETE /categories/{id}` | `CategoryApiTest`, `SharedAccountContourTest` | проверено |
| RUL-001 | Создание правила | `POST /rules` | `RuleApiTest`, `SharedAccountContourTest` | проверено |
| RUL-002 | Список, изменение, удаление правил | `GET/PATCH/DELETE /rules` | `RuleApiTest`, `SharedAccountContourTest` | проверено |
| RUL-003 | Порядок правил | `PUT /rules/order` | `RuleApiTest`, `SharedAccountContourTest` | проверено |
| RUL-004 | Правила при импорте | `POST /imports` | `RuleMatchingTest`, `ImportApiTest`, `SharedAccountContourTest` | проверено |
| RUL-005 | Применение правил к существующим | `POST /rules/apply` | `RuleApplyTest`, `SharedAccountContourTest` | проверено |
| TRX-001 | Список операций, фильтры, пагинация | `GET /transactions` | `TransactionListApiTest`, `SharedAccountContourTest` | проверено |
| TRX-002 | Смена категории | `PATCH /transactions/{id}` | `TransactionCategoryApiTest`, `SharedAccountContourTest` | проверено |
| TRX-003 | Массовая смена категории | `POST /transactions/categorize` | `TransactionCategoryApiTest`, `SharedAccountContourTest` | проверено |
| TRF-001 | Предложения пар, фильтр по `importId` | `GET /transfers/suggestions` | `TransferSuggestionTest`, `SharedAccountContourTest` | проверено |
| TRF-002 | Создание перевода | `POST /transfers` | `TransferApiTest`, `SharedAccountContourTest` | проверено |
| TRF-003 | Список и удаление переводов | `GET /transfers`, `DELETE /transfers/{id}` | `TransferApiTest` | проверено |
| TRF-004 | Переводы вне отчётов | `GET /reports/monthly`, `GET /budgets/{month}` | `ReportApiTest`, `BudgetApiTest` | проверено |
| IMP-001 | Загрузка файла | `POST /imports` | `ImportApiTest`, `SharedAccountContourTest` | проверено |
| IMP-002 | Валидация формата | `POST /imports` | `CsvParserTest`, `ImportValidationApiTest` | проверено |
| IMP-003 | Список ошибок, атомарность | `POST /imports` | `ImportValidationApiTest` | проверено |
| IMP-004 | Дедупликация по количеству | `POST /imports` | `ImportDedupTest`, `SharedAccountContourTest` | проверено |
| IMP-005 | Отчёт об импорте | `POST /imports` | `ImportApiTest`, `SharedAccountContourTest` | проверено |
| IMP-006 | История импортов | `GET /imports`, `GET /imports/{id}` | `ImportApiTest`, `SharedAccountContourTest` | проверено |
| IMP-007 | Параллельные загрузки | `POST /imports` | `ImportConcurrencyTest` | проверено |
| BUD-001 | Задать бюджет | `PUT /budgets/{month}/{categoryId}` | `BudgetApiTest`, `SharedAccountContourTest` | проверено |
| BUD-002 | Удалить бюджет | `DELETE /budgets/{month}/{categoryId}` | `BudgetApiTest`, `SharedAccountContourTest` | проверено |
| BUD-003 | Бюджет за месяц, факт | `GET /budgets/{month}` | `BudgetApiTest`, `SharedAccountContourTest` | проверено |
| REP-001 | Итоги месяца | `GET /reports/monthly` | `ReportApiTest`, `SharedAccountContourTest` | проверено |
| REP-002 | Разбивка по категориям | `GET /reports/monthly` | `ReportApiTest`, `SharedAccountContourTest` | проверено |
| REP-003 | Сравнение с бюджетом | `GET /reports/monthly` | `ReportApiTest`, `SharedAccountContourTest` | проверено |
| REP-004 | Валидация параметров | `GET /reports/monthly` | `ReportApiTest`, `SharedAccountContourTest` | проверено |
| REP-005 | Точность сумм | `GET /reports/monthly` | `ReportPrecisionTest` | проверено |
| LOG-001 | Лента журнала | `GET /accounts/{id}/changes` | `AccountChangeLogTest` | проверено |
| LOG-002 | Непрочитанные записи | `POST /accounts/{id}/changes/read` | `AccountChangeLogTest` | проверено |
| LOG-003 | Состав событий | изменяющие запросы общего счёта | `AccountChangeLogTest` | проверено |
| NFR-001 | Argon2id-хэши паролей | `POST /auth/register` | `AuthApiTest` | проверено |
| NFR-002 | Токен на всех эндпоинтах | все | `SecurityTest` | проверено |
| NFR-003 | Импорт 50 000 строк за 10 с | `POST /imports` | `ImportPerformanceTest` | проверено |
| NFR-004 | Лимиты размера и строк | `POST /imports` | `ImportValidationApiTest` | проверено |
| NFR-005 | Схема БД совпадает с миграциями | нет | `SchemaMigrationTest` (применение миграций на чистой БД и сверка таблиц; совпадение с сущностями проверяет `ddl-auto=validate`) | проверено |
| NFR-006 | Серверная пагинация | `GET /transactions` | `TransactionListApiTest` | проверено |
| NFR-007 | Запуск `docker compose up` | нет | ручная проверка: db, backend, frontend поднимаются, `/api/actuator/health` отвечает UP, миграции V1 и V2 применены | проверено |
| NFR-008 | Каждый критерий приёмки покрыт тестом | нет | сверка критериев спецификаций с `@DisplayName` и названиями тестов (см. «Итог сверки») | проверено |
| NFR-009 | Ответы API соответствуют `openapi.yaml` | все | `OpenApiContractTest` | проверено |

## Фронтенд

| ID | Требование | Экран | Тест | Статус |
|---|---|---|---|---|
| UI-001 | Вход и регистрация | `/login`, `/register` | `LoginPage.test.tsx` | проверено |
| UI-002 | Счета, общий счёт и приглашения | `/accounts` | `AccountsPage.test.tsx` | проверено |
| UI-003 | Категории и правила | `/categories` | `CategoriesPage.test.tsx`, `RulesTab.test.tsx` | проверено |
| UI-004 | Импорт, поиск переводов после загрузки | `/import` | `ImportPage.test.tsx` | проверено |
| UI-005 | Операции, даты обеих половин в диалоге переводов | `/transactions` | `TransactionsPage.test.tsx` | проверено |
| UI-006 | Бюджет | `/budget` | `BudgetPage.test.tsx` | проверено |
| UI-007 | Отчёт за месяц | `/report` | `ReportPage.test.tsx` | проверено |
| UI-008 | Тема оформления | шапка, `/login`, `/register` | `theme.test.tsx` | проверено |
| UI-009 | Журнал общего счёта | `/accounts` | `AccountsPage.test.tsx` | проверено |
| UI-010 | Общий месяц и контур бюджета и отчёта | `/budget`, `/report` | `BudgetPage.test.tsx`, `ReportPage.test.tsx` | проверено |

## Контрактные проверки

| Что проверяется | Как |
|---|---|
| `openapi.yaml` синтаксически и семантически валиден | `npx @redocly/cli lint specs/api/openapi.yaml` (ошибок нет; остались только предупреждения об отсутствии описаний у тегов) |
| Ответы бэкенда соответствуют схеме | `OpenApiContractTest`: успешные и ошибочные ответы всех групп эндпоинтов проверяются валидатором `swagger-request-validator` со строгой проверкой лишних полей. Спецификация читается из `../specs/api/openapi.yaml`, поэтому при запуске в Docker монтируйте корень репозитория (`-v "$PWD":/repo -w /repo/backend`) |
| TypeScript-клиент соответствует контракту | Генерация клиента из `openapi.yaml`, `tsc -b` и сборка фронтенда (`npm run build`) |

## Коды ошибок и источники

| Код | HTTP | Требование |
|---|---|---|
| `VALIDATION_ERROR` | 400 | все |
| `UNAUTHORIZED`, `INVALID_CREDENTIALS` | 401 | AUTH-002, AUTH-003 |
| `NOT_FOUND` | 404 | AUTH-005 и все ресурсы |
| `EMAIL_ALREADY_EXISTS` | 409 | AUTH-001 |
| `ACCOUNT_NAME_TAKEN` | 409 | ACC-001, ACC-003, ACC-007 |
| `CATEGORY_NAME_TAKEN` | 409 | CAT-001, CAT-003 |
| `CATEGORY_TYPE_MISMATCH` | 409 | TRX-002, TRX-003 |
| `TRANSACTION_IS_TRANSFER` | 409 | TRX-002 |
| `TRANSACTION_ALREADY_IN_TRANSFER` | 409 | TRF-002 |
| `BUDGET_CATEGORY_NOT_EXPENSE` | 409 | BUD-001 |
| `INVITEE_NOT_REGISTERED` | 409 | ACC-005 |
| `CANNOT_INVITE_SELF` | 409 | ACC-005 |
| `ACCOUNT_OWNERS_FULL` | 409 | ACC-005 |
| `INVITATION_PENDING` | 409 | ACC-005 |
| `ACCOUNT_NOT_SHARED` | 409 | ACC-005, ACC-009 |
| `ACCOUNT_LAST_OWNER` | 409 | ACC-009 |
| `INVALID_RULE_ORDER` | 400 | RUL-003 |
| `INVALID_TRANSFER` | 400 | TRF-002 |
| `IMPORT_VALIDATION_FAILED` | 400 | IMP-002, IMP-003 |
| `FILE_TOO_LARGE` | 413 | IMP-002, NFR-004 |

## Итог сверки

Критерии приёмки сопоставлены с тестами по ID в `@DisplayName` (бэкенд) и заголовкам `describe` (фронтенд). Критерии общего счёта, приглашений и журнала покрыты `SharedAccountInvitationTest`, `SharedAccountContourTest`, `AccountChangeLogTest`, `ImportConcurrencyTest` и тестами экранов: приглашение, отмена, отклонение, выход, индикатор в шапке, контур правил, два общих счёта и подпись «Контур». Сохранение месяца и контура между «Бюджетом» и «Отчётом» покрыто тестами UI-010. Расхождения контракта, найденные `OpenApiContractTest`: в схему `Problem` добавлено поле `instance` (его отдаёт Spring по RFC 7807), а `ImportProblem` и `ExpenseBreakdownItem` записаны без `allOf`, потому что `allOf` несовместим со строгой проверкой лишних свойств.
