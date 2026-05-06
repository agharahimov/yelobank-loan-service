plugins {
    java
    id("org.springframework.boot")
    id("io.spring.dependency-management")
}

description = "YeloBank Loan Processing Service"


dependencies {
    // Spring Boot WebFlux (Reactive REST framework)
    implementation("org.springframework.boot:spring-boot-starter-webflux")

    // Spring Data R2DBC (Reactive database access)
    implementation("org.springframework.boot:spring-boot-starter-data-r2dbc")

    // PostgreSQL R2DBC driver
    runtimeOnly("org.postgresql:r2dbc-postgresql")
    runtimeOnly("org.postgresql:postgresql")

    // Flyway (Database migration)
    implementation("org.flywaydb:flyway-core:9.22.3")

    // PostgreSQL support for Flyway (via JDBC driver above)

    // Spring JDBC (required for Flyway)
    implementation("org.springframework.boot:spring-boot-starter-jdbc")

    // Lombok (Boilerplate reduction)
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")

    // Spring Boot Actuator (Monitoring)
    implementation("org.springframework.boot:spring-boot-starter-actuator")

    // Testing
    testImplementation("org.springframework.boot:spring-boot-starter-test")
    testImplementation("io.projectreactor:reactor-test")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}


tasks.withType<Test> {
    useJUnitPlatform()
}

