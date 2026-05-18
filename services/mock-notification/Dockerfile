FROM eclipse-temurin:17-jdk

WORKDIR /app
COPY services/mock-notification/build/libs/*.jar app.jar

EXPOSE 8085
ENTRYPOINT ["java", "-jar", "app.jar"]
