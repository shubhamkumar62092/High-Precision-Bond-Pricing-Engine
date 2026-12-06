package com.yubi.bond;

import java.math.BigDecimal;
import java.time.LocalDate;

public record CashFlow(LocalDate paymentDate, BigDecimal amount, Type type) {
    public enum Type { COUPON, PRINCIPAL }
}
