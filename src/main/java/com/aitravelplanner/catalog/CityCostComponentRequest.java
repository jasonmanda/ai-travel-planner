package com.aitravelplanner.catalog;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

public record CityCostComponentRequest(
        @DecimalMin(value = "0.00", inclusive = true)
        @Digits(integer = 10, fraction = 2)
        BigDecimal amount,

        @Pattern(regexp = "[A-Z]{3}")
        String currency,

        @Size(max = 30)
        String pricingBasis,

        @Size(max = 20)
        String dataStatus,

        @Size(max = 180)
        String sourceName,

        @Size(max = 1000)
        String sourceUrl,

        @Size(max = 1000)
        String notes
) {
}
