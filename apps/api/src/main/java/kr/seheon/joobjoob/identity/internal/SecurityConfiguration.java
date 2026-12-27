package kr.seheon.joobjoob.identity.internal;

import java.time.Duration;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties({ IdentityProperties.class, EmailSignInProperties.class })
class SecurityConfiguration {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, Sessions sessions,
			@Value("${joobjoob.cors.allowed-origins}") List<String> allowedOrigins) throws Exception {
		return http
			.cors(cors -> cors.configurationSource(cors(allowedOrigins)))
			.authorizeHttpRequests(requests -> requests
				.requestMatchers(HttpMethod.POST, "/v1/guest-tokens", "/v1/notifications/apple").permitAll()
				// The API's own OpenAPI contract is public, like the web client that exposes the same routes.
				.requestMatchers(HttpMethod.GET, "/v1/openapi.json", "/v1/openapi.json.yaml").permitAll()
				// Image loaders send no token, and the images are the same for everyone.
				.requestMatchers(HttpMethod.GET, "/v1/source-images/*").permitAll()
				.requestMatchers("/v1/**").authenticated()
				.anyRequest().permitAll())
			// Keep CSRF enabled by default; ignore token-only API routes and Stalwart's server-to-server calls.
			.csrf(csrf -> csrf.ignoringRequestMatchers("/v1/**", "/internal/**"))
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(new HttpStatusEntryPoint(HttpStatus.UNAUTHORIZED)))
			.addFilterBefore(new BearerTokenFilter(sessions), UsernamePasswordAuthenticationFilter.class)
			.build();
	}

	/**
	 * Lets the web, served from its own origin, call {@code /v1} with a bearer token. No credentials are allowed:
	 * the API never reads cookies, so a page on another origin gains nothing it couldn't get from its own token.
	 */
	private static UrlBasedCorsConfigurationSource cors(List<String> allowedOrigins) {
		CorsConfiguration configuration = new CorsConfiguration();
		configuration.setAllowedOrigins(allowedOrigins);
		configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
		configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
		configuration.setMaxAge(Duration.ofHours(1));
		UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
		source.registerCorsConfiguration("/v1/**", configuration);
		return source;
	}

}
