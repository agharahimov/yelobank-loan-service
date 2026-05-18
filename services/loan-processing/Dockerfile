FROM eclipse-temurin:17-jdk

WORKDIR /app
COPY services/loan-processing/build/libs/*.jar app.jar

EXPOSE 8081
ENTRYPOINT ["java", "-jar", "app.jar"]
