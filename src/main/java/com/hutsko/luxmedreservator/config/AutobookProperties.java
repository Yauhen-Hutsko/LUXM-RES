package com.hutsko.luxmedreservator.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;

/**
 * Auto-booking settings. Bound from AUTOBOOK_* variables (.env).
 *
 * @param enabled  book the earliest matching slot automatically (otherwise only notify)
 * @param maxPrice highest price in PLN that may be booked; 0 = only visits covered by the medical package
 */
@ConfigurationProperties(prefix = "autobook")
public record AutobookProperties(Boolean enabled, BigDecimal maxPrice) {

    public AutobookProperties {
        if (enabled == null) enabled = true;
        if (maxPrice == null) maxPrice = BigDecimal.ZERO;
    }
}
