package com.spendwise.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties(prefix = "spendwise")
public record AppProperties(
        String dataDir,
        String publicUrl,
        boolean seedDemoData,
        boolean devMailboxEnabled,
        String mailFrom,
        Jwt jwt,
        Security security,
        RateLimit rateLimit,
        Ml ml
) {
    public record Jwt(String secret, Duration accessTokenTtl, Duration refreshTokenTtl) {}

    public record Security(boolean requireEmailVerification, List<String> corsOrigins) {}

    public record RateLimit(boolean enabled, int authPerMinute, int writePerMinute) {}

    public record Ml(int workers, long pollIntervalMs, int leaseSeconds, int maxAttempts,
                     double autoApplyThreshold, Double simulatedFailureRate) {
        public double failureRate() {
            return simulatedFailureRate == null ? 0.0 : simulatedFailureRate;
        }
    }
}
