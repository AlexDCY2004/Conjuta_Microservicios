FROM maven:3.9-eclipse-temurin-17 AS build

WORKDIR /workspace

COPY pom.xml ./
COPY src ./src
RUN mvn -B package

FROM eclipse-temurin:17-jre-jammy

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/*

WORKDIR /app
COPY --from=build /workspace/target/order-service-0.1.0-SNAPSHOT.jar ./app.jar

USER 10001

EXPOSE 8001

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
