FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml mvnw mvnw.cmd ./
COPY .mvn .mvn
COPY src src
RUN ./mvnw -DskipTests package
RUN cp "$(find /app/target -maxdepth 1 -type f -name 'auto-crawler-dataset-generator-0.0.1-SNAPSHOT-*.jar' ! -name '*.original' | head -n 1)" /app/app.jar

FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/app.jar app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
