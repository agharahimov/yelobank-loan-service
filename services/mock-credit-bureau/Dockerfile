FROM eclipse-temurin:17-jdk

WORKDIR /app
COPY services/mock-credit-bureau/build/libs/*.jar app.jar

EXPOSE 8082
ENTRYPOINT ["java", "-jar", "app.jar"]
