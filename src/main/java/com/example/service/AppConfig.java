package com.example.service;

import org.apache.commons.lang3.StringUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record AppConfig(Map<String, String> values) {

    public static AppConfig fromEnv(Set<String> requiredKeys) {
        Map<String, String> env = System.getenv();
        List<String> missing = requiredKeys.stream()
                .filter(key -> StringUtils.isBlank(env.get(key)))
                .sorted()
                .toList();
        if (!missing.isEmpty()) {
            throw new IllegalStateException("Missing required env vars: " + missing);
        }
        return new AppConfig(env);
    }

    public String getString(String key) {
        return values.get(key);
    }

    public String getString(String key, String defaultValue) {
        return StringUtils.defaultIfBlank(values.get(key), defaultValue);
    }

    public int getInt(String key, int defaultValue) {
        return Integer.parseInt(getString(key, String.valueOf(defaultValue)));
    }
}
