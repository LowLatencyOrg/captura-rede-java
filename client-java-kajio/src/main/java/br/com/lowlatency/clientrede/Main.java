package br.com.lowlatency.clientrede;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class Main {
    private static final Logger LOGGER = Logger.getLogger(Main.class.getName());
    private static final ZoneId DATABASE_ZONE = ZoneId.of("America/Sao_Paulo");

    private Main() {
    }

    public static void main(String[] args) throws Exception {
        Path configPath = args.length > 0
                ? Path.of(args[0])
                : Path.of("config", "application.properties");

        AppConfig config = AppConfig.load(configPath);
        DatabaseRepository database = new DatabaseRepository(config);
        NetworkCollector collector = new NetworkCollector(config.networkInterface());

        // O primeiro SELECT de limites ocorre antes do início da coleta contínua.
        Map<Metric, MetricThresholds> thresholds = database.loadThresholds();
        LOGGER.info(() -> "Limites carregados para servidor " + config.serverId()
                + ", componente " + config.componentId() + ". Interface: " + config.networkInterface());

        NetworkSnapshot previous = collector.capture();
        long previousSampleNanos = System.nanoTime();
        long intervalNanos = TimeUnit.SECONDS.toNanos(config.intervalSeconds());
        long nextExecutionNanos = previousSampleNanos + intervalNanos;
        long lastThresholdRefreshNanos = previousSampleNanos;
        long thresholdRefreshNanos = TimeUnit.SECONDS.toNanos(config.thresholdRefreshSeconds());

        LOGGER.info("Cliente de monitoramento iniciado. Intervalo: " + config.intervalSeconds() + " segundos.");

        while (!Thread.currentThread().isInterrupted()) {
            sleepUntil(nextExecutionNanos);

            NetworkSnapshot current;
            try {
                current = collector.capture();
            } catch (RuntimeException e) {
                LOGGER.log(Level.WARNING, "Falha na captura da interface de rede; este ciclo será ignorado.", e);
                nextExecutionNanos = System.nanoTime() + intervalNanos;
                continue;
            }

            long currentSampleNanos = System.nanoTime();
            double elapsedSeconds = (currentSampleNanos - previousSampleNanos) / 1_000_000_000.0;
            if (elapsedSeconds <= 0) {
                previous = current;
                previousSampleNanos = currentSampleNanos;
                nextExecutionNanos = currentSampleNanos + intervalNanos;
                continue;
            }

            EnumMap<Metric, BigDecimal> values = calculateValues(previous, current, elapsedSeconds);
            LocalDateTime timestamp = LocalDateTime.now(DATABASE_ZONE);
            List<DatabaseRepository.Reading> readings = buildReadings(values, thresholds, config, timestamp);

            try {
                database.insertReadings(readings);
                LOGGER.info(() -> "Leituras gravadas: " + formatValues(values));
            } catch (Exception e) {
                // A coleta continua. O ciclo que falhou na persistência não é reenviado.
                LOGGER.log(Level.SEVERE, "Falha ao persistir as leituras deste ciclo.", e);
            }

            previous = current;
            previousSampleNanos = currentSampleNanos;

            if (currentSampleNanos - lastThresholdRefreshNanos >= thresholdRefreshNanos) {
                try {
                    thresholds = database.loadThresholds();
                    lastThresholdRefreshNanos = currentSampleNanos;
                    LOGGER.info("Limites atualizados a partir da tabela limite.");
                } catch (Exception e) {
                    LOGGER.log(Level.WARNING,
                            "Não foi possível atualizar os limites; serão mantidos os últimos valores carregados.", e);
                }
            }

            nextExecutionNanos += intervalNanos;
            // Evita executar vários ciclos seguidos para compensar uma demora no banco.
            if (nextExecutionNanos <= System.nanoTime()) {
                nextExecutionNanos = System.nanoTime() + intervalNanos;
            }
        }
    }

    private static EnumMap<Metric, BigDecimal> calculateValues(
            NetworkSnapshot previous,
            NetworkSnapshot current,
            double elapsedSeconds
    ) {
        EnumMap<Metric, BigDecimal> values = new EnumMap<>(Metric.class);

        long sentBytes = counterDelta(current.bytesSent(), previous.bytesSent());
        long receivedBytes = counterDelta(current.bytesReceived(), previous.bytesReceived());
        long droppedPackets = counterDelta(current.droppedPackets(), previous.droppedPackets());
        long errorPackets = counterDelta(current.errorPackets(), previous.errorPackets());

        // Bytes acumulados são convertidos em KiB/s usando o intervalo real entre as amostras.
        values.put(Metric.BYTES_SENT, toKibibytesPerSecond(sentBytes, elapsedSeconds));
        values.put(Metric.BYTES_RECEIVED, toKibibytesPerSecond(receivedBytes, elapsedSeconds));
        values.put(Metric.DROPPED_PACKETS, BigDecimal.valueOf(droppedPackets));
        values.put(Metric.ERROR_PACKETS, BigDecimal.valueOf(errorPackets));
        return values;
    }

    private static long counterDelta(long current, long previous) {
        // Se o contador foi zerado (reinício do servidor/interface), não gera uma diferença negativa.
        return current >= previous ? current - previous : 0L;
    }

    private static BigDecimal toKibibytesPerSecond(long bytes, double elapsedSeconds) {
        BigDecimal denominator = BigDecimal.valueOf(1024)
                .multiply(BigDecimal.valueOf(elapsedSeconds));
        return BigDecimal.valueOf(bytes).divide(denominator, 2, RoundingMode.HALF_UP);
    }

    private static List<DatabaseRepository.Reading> buildReadings(
            Map<Metric, BigDecimal> values,
            Map<Metric, MetricThresholds> thresholds,
            AppConfig config,
            LocalDateTime timestamp
    ) {
        List<DatabaseRepository.Reading> readings = new ArrayList<>();
        for (Metric metric : Metric.values()) {
            AppConfig.MetricConfig metricConfig = config.metricConfigs().get(metric);
            BigDecimal value = values.get(metric).setScale(2, RoundingMode.HALF_UP);
            int alertId = thresholds.get(metric).classify(value, config);

            readings.add(new DatabaseRepository.Reading(
                    metricConfig.metricId(),
                    value,
                    metricConfig.unitId(),
                    timestamp,
                    alertId
            ));
        }
        return readings;
    }

    private static void sleepUntil(long deadlineNanos) throws InterruptedException {
        long remaining;
        while ((remaining = deadlineNanos - System.nanoTime()) > 0) {
            TimeUnit.NANOSECONDS.sleep(remaining);
        }
    }

    private static String formatValues(Map<Metric, BigDecimal> values) {
        return "enviados=" + values.get(Metric.BYTES_SENT) + " KiB/s, "
                + "recebidos=" + values.get(Metric.BYTES_RECEIVED) + " KiB/s, "
                + "descartados=" + values.get(Metric.DROPPED_PACKETS) + ", "
                + "erros=" + values.get(Metric.ERROR_PACKETS);
    }
}
