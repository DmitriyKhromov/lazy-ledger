#!/bin/sh
# Ждёт готовую схему (бэкенд уже прогнал Flyway) и загружает демо-данные.
# Повторный запуск ничего не меняет, если пользователь demo@example.com уже есть.
set -eu

exists=$(psql -tAc "SELECT 1 FROM users WHERE email = 'demo@example.com'" | tr -d '[:space:]')
if [ "$exists" = "1" ]; then
  echo "Пользователь demo@example.com уже есть, загрузка демо-данных пропущена."
  exit 0
fi

psql -v ON_ERROR_STOP=1 -f /seed.sql
echo "Демо-данные загружены. Вход: demo@example.com или partner@example.com / demo-pass-123"
