package br.com.lowlatency.clientrede;

import oshi.SystemInfo;
import oshi.hardware.HardwareAbstractionLayer;
import oshi.hardware.NetworkIF;

import java.util.List;
import java.util.Locale;

public final class NetworkCollector {
    private final NetworkIF networkIF;
    private final boolean windows;

    public NetworkCollector(String interfaceName) {
        HardwareAbstractionLayer hardware = new SystemInfo().getHardware();
        List<NetworkIF> interfaces = hardware.getNetworkIFs();

        this.networkIF = interfaces.stream()
                .filter(network -> network.getName().equalsIgnoreCase(interfaceName)
                        || network.getDisplayName().equalsIgnoreCase(interfaceName))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "Interface de rede '" + interfaceName + "' não encontrada. Interfaces disponíveis: "
                                + interfaces.stream()
                                .map(network -> network.getName() + " (" + network.getDisplayName() + ")")
                                .toList()
                ));

        this.windows = System.getProperty("os.name", "")
                .toLowerCase(Locale.ROOT)
                .contains("win");

        // Faz a primeira atualização para validar se a interface está acessível.
        if (!networkIF.updateAttributes()) {
            throw new IllegalStateException("Não foi possível atualizar os contadores da interface "
                    + networkIF.getName());
        }
    }

    public NetworkSnapshot capture() {
        // A OSHI recomenda não chamar updateAttributes com frequência maior que aproximadamente 1 segundo.
        // O intervalo padrão deste cliente é de 3 segundos.
        if (!networkIF.updateAttributes()) {
            throw new IllegalStateException("Falha ao coletar estatísticas da interface " + networkIF.getName());
        }

        long droppedPackets = networkIF.getInDrops();

        // Na OSHI, getCollisions() representa descartes de saída no Windows.
        // Em outros sistemas representa colisões, portanto não deve ser somado a descartes.
        if (windows) {
            droppedPackets += networkIF.getCollisions();
        }

        long errorPackets = networkIF.getInErrors() + networkIF.getOutErrors();

        return new NetworkSnapshot(
                networkIF.getBytesSent(),
                networkIF.getBytesRecv(),
                droppedPackets,
                errorPackets
        );
    }
}
