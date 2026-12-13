package com.lazyledger.common;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Денежные значения в API: строки ровно с двумя знаками после точки. */
public final class Money {

    private Money() {
    }

    public static String format(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
