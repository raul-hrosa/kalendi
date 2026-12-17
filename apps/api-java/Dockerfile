# Imagem de produção da API. Dois estágios: compila com o JDK e roda só com o JRE, como usuário comum.
FROM eclipse-temurin:25-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
RUN ./mvnw -B -q -DskipTests package && cp target/*.jar /app.jar

FROM eclipse-temurin:25-jre
RUN useradd --system --uid 10001 --no-create-home app
USER app
COPY --from=build /app.jar /app/app.jar
# UTF-8 também nas variáveis de ambiente (nomes com acento, como em MAIL_FROM).
ENV LC_ALL=C.UTF-8 \
    NODE_ENV=production \
    API_PORT=3001 \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=65 -XX:+ExitOnOutOfMemoryError"
EXPOSE 3001
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
