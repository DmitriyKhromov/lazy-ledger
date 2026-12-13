package com.lazyledger.transactions;

import java.math.BigDecimal;
import java.util.UUID;

/** Сумма и число операций по категории ({@code categoryId == null} для неразнесённых). */
public record CategorySum(UUID categoryId, BigDecimal total, long count) {
}
