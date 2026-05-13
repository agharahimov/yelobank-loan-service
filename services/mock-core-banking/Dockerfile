FROM eclipse-temurin:17-jdk

WORKDIR /workspace
COPY . .
RUN chmod +x ./gradlew

EXPOSE 8083
ENTRYPOINT ["./gradlew", ":services:mock-core-banking:bootRun", "--no-daemon"]
