package br.com.lowlatency.clientrede;

public record NetworkSnapshot(
        long bytesSent,
        long bytesReceived,
        long droppedPackets,
        long errorPackets
) {
}
