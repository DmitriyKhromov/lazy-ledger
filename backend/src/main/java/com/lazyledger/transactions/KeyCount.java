package com.lazyledger.transactions;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Число операций счёта с одинаковым ключом (дата, сумма, описание); используется при дедупликации импорта. */
public record KeyCount(LocalDate bookedOn, BigDecimal amount, String description, long count) {
}
