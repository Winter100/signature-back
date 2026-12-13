FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /app

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
COPY src/main ./src/main
RUN sed -i 's/\r$//' gradlew && sh ./gradlew --no-daemon bootJar
RUN cp build/libs/*.jar /app/application.jar

FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

COPY --from=build /app/application.jar ./application.jar

USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/application.jar"]
