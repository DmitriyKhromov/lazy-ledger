package com.lazyledger.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app")
public record AppProperties(Jwt jwt, @DefaultValue Argon2 argon2) {

    public record Jwt(String secret, @DefaultValue("12h") Duration ttl) {
    }

    /** Параметры Argon2id (NFR-001). */
    public record Argon2(
            @DefaultValue("19456") int memoryKib,
            @DefaultValue("2") int iterations,
            @DefaultValue("1") int parallelism,
            @DefaultValue("16") int saltLength,
            @DefaultValue("32") int hashLength) {
    }
}
