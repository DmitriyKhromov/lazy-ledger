package com.lazyledger.accounts;

import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

public class AccountChangeReadId implements Serializable {

    private UUID accountId;
    private UUID userId;

    public AccountChangeReadId() {
    }

    public AccountChangeReadId(UUID accountId, UUID userId) {
        this.accountId = accountId;
        this.userId = userId;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof AccountChangeReadId that)) {
            return false;
        }
        return Objects.equals(accountId, that.accountId) && Objects.equals(userId, that.userId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(accountId, userId);
    }
}
