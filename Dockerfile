FROM eclipse-temurin:25-jre
WORKDIR /app
COPY java-rede-1.0.jar /app/java-rede-1.0.jar
CMD ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "/app/java-rede-1.0.jar"]
