rootProject.name = "yelobank-loan-service"

include(
    "services:api-gateway",
    "services:loan-processing",
    "services:mock-credit-bureau",
    "services:mock-core-banking",
    "services:mock-kyc-service",
    "services:mock-notification"
)

