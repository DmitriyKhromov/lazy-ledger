package com.lazyledger.accounts;

import java.util.UUID;

/** Контур категорий, правил, бюджета и отчёта: личный или общего счёта. */
public record Contour(UUID userId, UUID accountId) {

    public static Contour personal(UUID userId) {
        return new Contour(userId, null);
    }

    public static Contour shared(UUID accountId) {
        return new Contour(null, accountId);
    }

    public boolean isPersonal() {
        return accountId == null;
    }
}
