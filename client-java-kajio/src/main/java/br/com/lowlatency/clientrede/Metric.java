package br.com.lowlatency.clientrede;

public enum Metric {
    BYTES_SENT("bytes-sent"),
    BYTES_RECEIVED("bytes-received"),
    DROPPED_PACKETS("dropped-packets"),
    ERROR_PACKETS("error-packets");

    private final String configKey;

    Metric(String configKey) {
        this.configKey = configKey;
    }

    public String configKey() {
        return configKey;
    }
}
