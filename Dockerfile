FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY openapi openapi
COPY market-app/pom.xml market-app/pom.xml
COPY payment-service/pom.xml payment-service/pom.xml
RUN ./mvnw -B -q -DskipTests dependency:go-offline
COPY market-app/src market-app/src
COPY payment-service/src payment-service/src
ARG MODULE=market-app
RUN ./mvnw -B -q -DskipTests -pl ${MODULE} -am package

FROM eclipse-temurin:21-jre
RUN useradd --system --create-home market
WORKDIR /app
ARG MODULE=market-app
COPY --from=build /build/${MODULE}/target/*-0.0.1-SNAPSHOT.jar app.jar
RUN mkdir -p /app/data && chown market:market /app/data
USER market
EXPOSE 8080 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
