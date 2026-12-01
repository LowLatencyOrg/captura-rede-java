package br.com.lowlatency.clientrede;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class DatabaseRepository {
    private static final String SELECT_LIMITS = """
        SELECT fk_metrica, fk_alerta, valor
        FROM limite
        WHERE fk_servidor = ?
          AND fk_componente = ?
          AND fk_metrica IN (?, ?, ?, ?)
          AND fk_alerta IN (?, ?)
        """;

    private static final String INSERT_READING = """
        INSERT INTO leitura
          (fk_servidor, fk_componente, fk_metrica, valor,
          fk_unidade_medida, dia_hora, fk_alerta)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """;

    private final AppConfig config;

    public record Reading(
            int metricId,
            BigDecimal value,
            int unitId,
            LocalDateTime timestamp,
            int alertId
    ) {
    }

    public DatabaseRepository(AppConfig config) {
        this.config = config;
    }

    public Map<Metric, MetricThresholds> loadThresholds() throws SQLException {
        EnumMap<Metric, Map<Integer, BigDecimal>> valuesByMetric = new EnumMap<>(Metric.class);
        for (Metric metric : Metric.values()) {
            valuesByMetric.put(metric, new HashMap<>());
        }

        try (Connection connection = openConnection();
             PreparedStatement statement = connection.prepareStatement(SELECT_LIMITS)) {

            statement.setInt(1, config.serverId());
            statement.setInt(2, config.componentId());
            statement.setInt(3, config.metricConfigs().get(Metric.BYTES_SENT).metricId());
            statement.setInt(4, config.metricConfigs().get(Metric.BYTES_RECEIVED).metricId());
            statement.setInt(5, config.metricConfigs().get(Metric.DROPPED_PACKETS).metricId());
            statement.setInt(6, config.metricConfigs().get(Metric.ERROR_PACKETS).metricId());
            statement.setInt(7, config.alertWarningId());
            statement.setInt(8, config.alertCriticalId());

            try (ResultSet result = statement.executeQuery()) {
                while (result.next()) {
                    int metricId = result.getInt("fk_metrica");
                    int alertId = result.getInt("fk_alerta");
                    BigDecimal limit = result.getBigDecimal("valor");

                    for (Metric metric : Metric.values()) {
                        if (config.metricConfigs().get(metric).metricId() == metricId) {
                            BigDecimal previous = valuesByMetric.get(metric).put(alertId, limit);
                            if (previous != null) {
                                throw new SQLException("Mais de um limite encontrado para a métrica "
                                        + metric + " e o alerta " + alertId);
                            }
                            break;
                        }
                    }
                }
            }
        }

        EnumMap<Metric, MetricThresholds> thresholds = new EnumMap<>(Metric.class);

        for (Metric metric : Metric.values()) {
            Map<Integer, BigDecimal> byAlert = valuesByMetric.get(metric);

            BigDecimal warning = byAlert.get(config.alertWarningId());
            BigDecimal critical = byAlert.get(config.alertCriticalId());

            if (warning == null || critical == null) {
                throw new SQLException("Limites incompletos para a métrica " + metric
                        + " (id_metrica=" + config.metricConfigs().get(metric).metricId()
                        + "). São necessárias duas linhas em limite: alerta e crítico.");
            }

            try {
                thresholds.put(metric, new MetricThresholds(warning, critical));
            } catch (IllegalArgumentException e) {
                throw new SQLException("Configuração inválida dos limites para a métrica " + metric, e);
            }
        }

        return Map.copyOf(thresholds);
    }

    public void insertReadings(List<Reading> readings) throws SQLException {
        if (readings == null || readings.isEmpty()) {
            return;
        }

        // Uma transação por ciclo: ou as quatro métricas são gravadas, ou nenhuma é.
        try (Connection connection = openConnection()) {
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(INSERT_READING)) {
                for (Reading reading : readings) {
                    statement.setInt(1, config.serverId());
                    statement.setInt(2, config.componentId());
                    statement.setInt(3, reading.metricId());
                    statement.setBigDecimal(4, reading.value().setScale(2, RoundingMode.HALF_UP));
                    statement.setInt(5, reading.unitId());
                    statement.setObject(6, reading.timestamp());
                    statement.setInt(7, reading.alertId());
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (SQLException e) {
                connection.rollback();
                throw e;
            }
        }
    }

    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(config.jdbcUrl(), config.dbUser(), config.dbPassword());
    }
}
