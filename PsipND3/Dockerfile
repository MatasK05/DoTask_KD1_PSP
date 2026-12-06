FROM maven:3.9.11-eclipse-temurin-21 AS build
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B dependency:go-offline
COPY src/main src/main
RUN --mount=type=cache,target=/root/.m2 mvn -B -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre
WORKDIR /app
COPY --from=build /src/target/dotask-*.jar /app/dotask.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-Duser.timezone=UTC","-jar","/app/dotask.jar"]
