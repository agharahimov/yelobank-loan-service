package az.yelobank.loan.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.GlobalOpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String BEARER_AUTH = "bearerAuth";
    private static final String CORRELATION_HEADER = "X-Correlation-ID";

    @Bean
    public OpenAPI loanProcessingOpenAPI() {
        return new OpenAPI()
                .info(new Info().title("YeloBank Loan Processing API"))
                .components(new Components()
                        .addSecuritySchemes(BEARER_AUTH, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                .addSecurityItem(new SecurityRequirement().addList(BEARER_AUTH));
    }

    @Bean
    public GlobalOpenApiCustomizer correlationIdHeaderCustomizer() {
        return openApi -> {
            if (openApi.getPaths() == null) {
                return;
            }

            openApi.getPaths().values().forEach(pathItem ->
                    pathItem.readOperations().forEach(operation -> {
                        boolean alreadyPresent = operation.getParameters() != null
                                && operation.getParameters().stream()
                                .anyMatch(parameter -> CORRELATION_HEADER.equals(parameter.getName()));

                        if (!alreadyPresent) {
                            operation.addParametersItem(new Parameter()
                                    .in("header")
                                    .name(CORRELATION_HEADER)
                                    .required(false)
                                    .schema(new StringSchema()));
                        }
                    })
            );
        };
    }
}
