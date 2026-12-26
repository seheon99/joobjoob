package kr.seheon.joobjoob;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.Discriminator;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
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
import org.springframework.http.HttpStatus;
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

	static final String PROBLEM_DETAIL = "ProblemDetail";

	static final String PROBLEM_JSON = "application/problem+json";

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
			.components(new Components()
				.addSecuritySchemes(BEARER, new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("bearer"))
				.addSchemas(PROBLEM_DETAIL, problemDetail()))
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
			// Spring answers 400 itself for a malformed body or a path, query or header value of the wrong type.
			boolean takesInput = operation.getRequestBody() != null
					|| (operation.getParameters() != null && !operation.getParameters().isEmpty());
			if (takesInput) {
				operation.getResponses().addApiResponse("400", problem(HttpStatus.BAD_REQUEST));
			}
			ErrorResponses errors = handler.getMethodAnnotation(ErrorResponses.class);
			if (errors != null) {
				for (HttpStatus status : errors.value()) {
					operation.getResponses().addApiResponse(String.valueOf(status.value()), problem(status));
				}
			}
			String controller = handler.getBeanType().getSimpleName().replaceFirst("Controller$", "");
			String method = handler.getMethod().getName();
			return operation.operationId(Character.toLowerCase(controller.charAt(0)) + controller.substring(1)
					+ Character.toUpperCase(method.charAt(0)) + method.substring(1));
		};
	}

	@Bean
	OpenApiCustomizer publicOperations() {
		return api -> {
			// Mirrors the permitAll rules in SecurityConfiguration.
			Optional.ofNullable(api.getPaths().get("/v1/guest-tokens"))
				.map(PathItem::getPost)
				.ifPresent(operation -> operation.setSecurity(List.of()));
			// Every other operation inherits the bearer requirement, so it can be refused without a valid token. The
			// security filter answers that 401 with no body, so no 401 promises one, even where a handler also refuses
			// with a problem detail (sign-in, for an ID token).
			api.getPaths().values().stream()
				.flatMap(path -> path.readOperations().stream())
				.filter(operation -> operation.getSecurity() == null)
				.forEach(operation -> operation.getResponses().addApiResponse("401",
						new ApiResponse().description("Missing, expired or revoked bearer token")));
		};
	}

	/**
	 * springdoc lists the subscription list's item types as a bare {@code oneOf}. Without the discriminator a
	 * generated client decodes each item as whichever type parses first.
	 */
	@Bean
	OpenApiCustomizer subscriptionKinds() {
		return api -> {
			Schema<?> list = (Schema<?>) api.getComponents().getSchemas().get("SubscriptionList");
			Schema<?> subscriptions = (Schema<?>) list.getProperties().get("subscriptions");
			subscriptions.getItems().discriminator(new Discriminator().propertyName("kind")
				.mapping("NEWSLETTER", "#/components/schemas/NewsletterSubscriptionEntry")
				.mapping("REQUEST", "#/components/schemas/NewsletterRequestEntry"));
		};
	}

	private static ApiResponse problem(HttpStatus status) {
		return new ApiResponse().description(status.getReasonPhrase())
			.content(new Content().addMediaType(PROBLEM_JSON,
					new MediaType().schema(new Schema<>().$ref("#/components/schemas/" + PROBLEM_DETAIL))));
	}

	/** RFC 9457, as Spring MVC writes it with {@code spring.mvc.problemdetails.enabled}. */
	private static Schema<?> problemDetail() {
		return new ObjectSchema()
			.addProperty("type", new StringSchema().format("uri-reference"))
			.addProperty("title", new StringSchema())
			.addProperty("status", new IntegerSchema())
			.addProperty("detail", new StringSchema().description("Shown to the user when present"))
			.addProperty("instance", new StringSchema().format("uri-reference"));
	}

}
