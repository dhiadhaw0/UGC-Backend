# Image de production du backend YouGC (multi-étapes). Construire depuis la racine : docker build -t yougc-backend .

# --- Étape 1 : compilation (JDK + Maven wrapper). Les dépendances sont mises en cache tant que le pom ne change pas. ---
FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src src
# Les tests tournent en CI (./mvnw verify) : l'image ne rejoue pas Testcontainers.
RUN ./mvnw -B -q -DskipTests package \
    && java -Djarmode=tools -jar target/*.jar extract --layers --destination /workspace/layers

# --- Étape 2 : exécution (JRE seul, utilisateur sans privilèges, couches Spring Boot pour un cache d'image efficace). ---
FROM eclipse-temurin:21-jre-alpine AS runtime
RUN addgroup -S yougc && adduser -S -u 10001 -G yougc yougc
WORKDIR /app
COPY --from=build /workspace/layers/dependencies/ ./
COPY --from=build /workspace/layers/spring-boot-loader/ ./
COPY --from=build /workspace/layers/snapshot-dependencies/ ./
COPY --from=build /workspace/layers/application/ ./
USER yougc

ENV SPRING_PROFILES_ACTIVE=prod \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError"
EXPOSE 8080
HEALTHCHECK --interval=20s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -qO- http://localhost:8080/api/v1/health >/dev/null || exit 1
# Toute la configuration (secrets compris) vient de l'environnement : voir .env.example.
ENTRYPOINT ["sh", "-c", "exec java -jar /app/*.jar"]
