# ---- build ----
FROM maven:3-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q package -DskipTests

# ---- run ----
FROM eclipse-temurin:25-jre
RUN useradd --system --uid 1001 app && mkdir -p /app/data && chown app /app/data
USER app
WORKDIR /app
COPY --from=build /src/target/luxmed-reservator-*.jar app.jar
ENV TZ=Europe/Warsaw
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/app.jar"]
