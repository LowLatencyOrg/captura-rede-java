package br.com.lowlatency.clientrede;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import java.util.Properties;

public record   AppConfig(
        String jdbcUrl,
        String dbUser,
        String dbPassword,
        int serverId,
        int componentId,
        String networkInterface,
        int intervalSeconds,
        int thresholdRefreshSeconds,
        int alertNormalId,
        int alertWarningId,
        int alertCriticalId,
        Map<Metric, MetricConfig> metricConfigs
) {
    public record MetricConfig(int metricId, int unitId) {
    }

    public static AppConfig load(Path path) throws IOException {
        Properties p = new Properties();
        try (InputStream input = Files.newInputStream(path)) {
            p.load(input);
        }

        EnumMap<Metric, MetricConfig> metricConfigs = new EnumMap<>(Metric.class);
        for (Metric metric : Metric.values()) {
            String prefix = "metric." + metric.configKey();
            metricConfigs.put(metric, new MetricConfig(
                    requiredInt(p, prefix + ".id"),
                    requiredInt(p, prefix + ".unit-id")
            ));
        }

        int interval = intValue(p, "monitor.interval-seconds", 3);
        int refresh = intValue(p, "monitor.threshold-refresh-seconds", 300);
        if (interval < 1) {
            throw new IllegalArgumentException("monitor.interval-seconds deve ser maior que zero.");
        }
        if (refresh < 1) {
            throw new IllegalArgumentException("monitor.threshold-refresh-seconds deve ser maior que zero.");
        }

        return new AppConfig(
                required(p, "db.url"),
                required(p, "db.user"),
                p.getProperty("db.password", ""),
                requiredInt(p, "monitor.server-id"),
                requiredInt(p, "monitor.component-id"),
                required(p, "monitor.interface"),
                interval,
                refresh,
                requiredInt(p, "alert.id.normal"),
                requiredInt(p, "alert.id.warning"),
                requiredInt(p, "alert.id.critical"),
                Map.copyOf(metricConfigs)
        );
    }

    private static String required(Properties p, String key) {
        String value = p.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Propriedade obrigatória ausente: " + key);
        }
        return value.trim();
    }

    private static int requiredInt(Properties p, String key) {
        String value = required(p, key);
        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("A propriedade " + key + " deve ser um número inteiro.", e);
        }
    }

    private static int intValue(Properties p, String key, int defaultValue) {
        String value = p.getProperty(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("A propriedade " + key + " deve ser um número inteiro.", e);
        }
    }
}
