FROM eclipse-temurin:17-jdk

WORKDIR /workspace
COPY . .
RUN chmod +x ./gradlew

EXPOSE 8084
ENTRYPOINT ["./gradlew", ":services:mock-kyc-service:bootRun", "--no-daemon"]
