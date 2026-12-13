package com.lazyledger.transactions;

import java.time.LocalDate;
import java.util.UUID;

/** Операция в ответах API; сумма в виде строки с двумя знаками (например, {@code "-180.00"}). */
public record TransactionDto(
        UUID id,
        UUID accountId,
        String accountName,
        UUID importId,
        LocalDate bookedOn,
        String amount,
        String description,
        UUID categoryId,
        String categoryName,
        UUID transferId) {
}
