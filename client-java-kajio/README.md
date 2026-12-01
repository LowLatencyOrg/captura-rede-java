# SPOT - Cliente Java de monitoramento de rede

Cliente de exemplo em Java 17 que usa OSHI para coletar estatisticas de uma interface de rede e persiste quatro metricas na tabela `leitura` do MySQL.

## O que coleta

1. Bytes enviados: delta de bytes convertido para KiB/s.
2. Bytes recebidos: delta de bytes convertido para KiB/s.
3. Pacotes descartados: delta de descartes de entrada; no Windows, soma tambem os descartes de saida expostos pela OSHI por meio de `getCollisions()`.
4. Pacotes com erro: delta da soma dos erros de entrada e de saida.

Os contadores da interface sao acumulados desde a inicializacao. Por isso, o cliente coleta duas amostras e calcula a diferenca entre elas. O primeiro ciclo estabelece a amostra inicial; a primeira gravacao ocorre depois de um intervalo.

## Requisitos

- JDK 17 ou superior
- Maven 3.8 ou superior
- MySQL acessivel pela maquina onde o cliente roda
- A tabela `leitura` e as tabelas `limite`, `metrica`, `alerta` e `unidade_medida` previamente criadas

## Configuracao

1. Copie `config/application.properties` para `config/application.properties`.
2. Informe os dados de conexao MySQL.
3. Informe `monitor.server-id` e `monitor.component-id`.
4. Informe o nome da interface de rede em `monitor.interface`.
5. Substitua os IDs de alerta, metrica e unidade pelos IDs reais do seu banco.

Unidades esperadas neste exemplo:

- `bytes-sent` e `bytes-received`: unidade cadastrada como KiB/s.
- `dropped-packets` e `error-packets`: unidade cadastrada como pacote/evento.

## Limites

O cliente consulta a tabela `limite` pelo servidor, componente e quatro IDs de métrica configurados. Para cada métrica, espera encontrar três linhas: uma para o ID de alerta normal, uma para alerta e uma para crítico.

A regra implementada considera que `limite.valor` representa o patamar de ativação de cada nível, em ordem crescente:

- valor abaixo do limite de alerta: NORMAL;
- valor maior ou igual ao limite de alerta e abaixo do crítico: ALERTA;
- valor maior ou igual ao limite crítico: CRÍTICO.

O registro NORMAL também é carregado e a configuração é validada para garantir `normal <= alerta <= crítico`. Caso o seu banco use `valor` como limite máximo permitido de cada faixa, a regra de classificação deve ser invertida/adaptada.

Os limites são carregados na inicialização e atualizados novamente a cada `monitor.threshold-refresh-seconds` (padrão: 300 segundos).

## Execucao

Na pasta `client-java-kajio`, gere e execute o JAR com as dependências incluídas:

```bash
mvn clean package
java -jar lowlatency-network-client-1.0.0.jar
```

O Maven gera o JAR ao lado de `config`, `src` e `target`. Por padrão, o cliente lê `config/application.properties` a partir do diretório de execução. Você também pode passar o caminho do arquivo como primeiro argumento:

```bash
java -jar lowlatency-network-client-1.0.0.jar /caminho/application.properties
```

### Execução via Maven

Na raiz do projeto:

```bash
mvn clean compile exec:java
```

Também é possível informar outro caminho de configuração:

```bash
mvn exec:java -Dexec.args="/caminho/application.properties"
```

## Observacoes importantes

- Cada ciclo grava quatro linhas em `leitura`, uma por métrica, dentro de uma única transação.
- O `dia_hora` é gravado usando o fuso `America/Sao_Paulo`.
- O primeiro ciclo apenas cria a linha de base dos contadores. A primeira persistência ocorre aproximadamente três segundos depois.
- Se o processo ou a interface reiniciar e o contador diminuir, o delta daquele contador é tratado como zero para evitar valor negativo.
- A OSHI não expõe um contador universal de descartes de saída. `getInDrops()` representa descartes recebidos. No Windows, `getCollisions()` representa descartes de saída; em outros sistemas representa colisões e não deve ser somado como se fosse descarte.
- Para obter dados de uma interface específica, configure o nome correto. Evite somar indiscriminadamente interfaces físicas, virtuais, loopback, bridges e bonds, pois isso pode duplicar contadores.
- O projeto abre uma conexão JDBC por operação de leitura de limites ou persistência. Para implantação de produção e muitos servidores, recomenda-se adicionar pool de conexões, retentativa durável e monitoramento da saúde do próprio agente.
