# syntax=docker/dockerfile:1
# ---------------------------------------------------------------- 1. Збірка (JDK + Maven Wrapper; Node.js завантажує Maven)
FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline -Dskip.frontend=true || true
COPY frontend frontend
COPY src src
RUN ./mvnw -B -q -DskipTests package

# ---------------------------------------------------------------- 2. Легкий образ для запуску
FROM eclipse-temurin:21-jre
WORKDIR /app
RUN useradd --system --uid 10001 spendwise && mkdir -p /app/data && chown spendwise /app/data
COPY --from=build /src/target/spendwise.jar /app/spendwise.jar
USER spendwise
ENV SPENDWISE_DATA_DIR=/app/data \
    JAVA_OPTS="-XX:MaxRAMPercentage=75"
VOLUME ["/app/data"]
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/spendwise.jar"]
