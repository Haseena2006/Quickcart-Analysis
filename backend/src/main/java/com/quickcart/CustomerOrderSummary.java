package com.quickcart;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public record CustomerOrderSummary(
        Long customerId,
        Long orderCount,
        BigDecimal spent,
        LocalDateTime lastOrder) {}
