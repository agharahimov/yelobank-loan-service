FROM eclipse-temurin:17-jdk

WORKDIR /app
COPY services/mock-kyc-service/build/libs/*.jar app.jar

EXPOSE 8084
ENTRYPOINT ["java", "-jar", "app.jar"]
