package br.com.lowlatency.clientrede;

import java.math.BigDecimal;

public record MetricThresholds(
        BigDecimal warning,
        BigDecimal critical
) {
    public MetricThresholds {
        if (warning == null || critical == null) {
            throw new IllegalArgumentException(
                    "Cada métrica precisa de dois limites: alerta e crítico."
            );
        }

        if (warning.compareTo(critical) >= 0) {
            throw new IllegalArgumentException(
                    "O limite de alerta deve ser menor que o limite crítico."
            );
        }
    }

    public int classify(BigDecimal value, AppConfig config) {
        if (value.compareTo(critical) >= 0) {
            return config.alertCriticalId();
        }

        if (value.compareTo(warning) >= 0) {
            return config.alertWarningId();
        }

        return config.alertNormalId();
    }
}