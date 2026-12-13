package com.lazyledger.transactions;

import java.util.UUID;

/** Число операций счёта (проекция агрегирующего запроса). */
public record AccountCount(UUID accountId, long count) {
}
