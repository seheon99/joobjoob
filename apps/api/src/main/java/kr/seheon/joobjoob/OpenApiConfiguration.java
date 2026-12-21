package kr.seheon.joobjoob;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import java.util.Optional;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.servlet.config.annotation.ViewControllerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * The contract native clients generate from, served as JSON at {@code /v1/openapi.json} and as YAML at
 * {@code /v3/api-docs.yaml}, and committed as {@code openapi.yaml}, which {@code OpenApiContractTests} keeps equal
 * to what is served. Every operation needs a bearer token except issuing a guest token.
 */
@Configuration(proxyBeanMethods = false)
class OpenApiConfiguration {

	static final String BEARER = "bearer";

	/**
	 * springdoc serves YAML at the JSON path plus {@code .yaml}, which is {@code /v1/openapi.json.yaml} here. The
	 * YAML keeps the address it was first published at.
	 */
	@Bean
	WebMvcConfigurer yamlContract() {
		return new WebMvcConfigurer() {
			@Override
			public void addViewControllers(ViewControllerRegistry registry) {
				registry.addViewController("/v3/api-docs.yaml").setViewName("forward:/v1/openapi.json.yaml");
			}
		};
	}

	@Bean
	OpenAPI joobjoobApi() {
		return new OpenAPI()
			.info(new Info().title("joobjoob API").version("v1"))
			// A fixed relative server keeps the contract identical whatever host or port generated it.
			.servers(List.of(new Server().url("/")))
			.components(new Components().addSecuritySchemes(BEARER,
					new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer")))
			.addSecurityItem(new SecurityRequirement().addList(BEARER));
	}

	/**
	 * Names each operation after its controller and method, such as {@code rssSubscriptionSubscribe}. springdoc's
	 * default is the bare method name with a suffix like {@code _1} on clashes, which depends on scan order and would
	 * rename generated client methods at random.
	 */
	@Bean
	OperationCustomizer operationIds() {
		return (operation, handler) -> {
			// The bearer security scheme carries the token. A handler that reads the header itself must not also
			// publish it as a parameter, or generated clients ask for the token twice.
			if (operation.getParameters() != null) {
				operation.getParameters().removeIf(parameter ->
						"header".equals(parameter.getIn()) && HttpHeaders.AUTHORIZATION.equalsIgnoreCase(parameter.getName()));
			}
			String controller = handler.getBeanType().getSimpleName().replaceFirst("Controller$", "");
			String method = handler.getMethod().getName();
			return operation.operationId(Character.toLowerCase(controller.charAt(0)) + controller.substring(1)
					+ Character.toUpperCase(method.charAt(0)) + method.substring(1));
		};
	}

	@Bean
	OpenApiCustomizer publicOperations() {
		// Mirrors the permitAll rules in SecurityConfiguration.
		return api -> Optional.ofNullable(api.getPaths().get("/v1/guest-tokens"))
			.map(PathItem::getPost)
			.ifPresent(operation -> operation.setSecurity(List.of()));
	}

}
