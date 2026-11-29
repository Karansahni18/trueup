package com.karan.trueup.reconciliation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ReconciliationConfig {

    @Bean
    ReconciliationMatcher reconciliationMatcher(
            @Value("${trueup.reconciliation.tolerance-days:3}") int toleranceDays) {
        return new ReconciliationMatcher(toleranceDays);
    }
}