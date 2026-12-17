package com.rhrosa.automation.common.web;

import java.util.List;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import com.rhrosa.automation.auth.AuthMode;
import com.rhrosa.automation.auth.AuthenticationFilter;
import com.rhrosa.automation.auth.MembershipRepository;
import com.rhrosa.automation.auth.RouteModes;
import com.rhrosa.automation.auth.TokenService;
import com.rhrosa.automation.auth.UserRepository;
import com.rhrosa.automation.common.error.ApiErrorWriter;
import com.rhrosa.automation.common.error.ErrorCode;
import com.rhrosa.automation.common.error.ErrorMessages;
import com.rhrosa.automation.common.tenant.TenantContextFilter;
import com.rhrosa.automation.billing.SubscriptionFilter;
import com.rhrosa.automation.billing.SubscriptionRepository;
import com.rhrosa.automation.config.AppProperties;
import com.rhrosa.automation.tenant.TenantRepository;

/**
 * Cadeia de segurança: sem sessão, sem form/basic, nega por padrão. O CSRF do Spring fica desligado
 * porque a defesa é SameSite=Lax + OriginCheckFilter. A autenticação por JWT fica no AuthenticationFilter.
 */
@Configuration
public class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http, ApiErrorWriter writer, AppProperties props,
			TokenService tokens, UserRepository users, MembershipRepository memberships, TenantRepository tenants,
			SubscriptionRepository subscriptions)
			throws Exception {
		boolean docsOn = props.docsOn();
		var authentication = new AuthenticationFilter(tokens, users, memberships, tenants, writer,
				uri -> docsOn && DocsPaths.matches(uri));
		// Cabeçalhos de resposta são do SecurityHeadersFilter (Spring Security não escreve os seus).
		http.headers(AbstractHttpConfigurer::disable)
				.csrf(AbstractHttpConfigurer::disable)
				.httpBasic(AbstractHttpConfigurer::disable)
				.formLogin(AbstractHttpConfigurer::disable)
				.logout(AbstractHttpConfigurer::disable)
				.sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.authorizeHttpRequests(a -> {
					// O corpo do erro é montado pelo ApiErrorController; a decisão de acesso já foi tomada.
					a.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();
					a.requestMatchers(request -> RouteModes.of(request.getMethod(), request.getRequestURI()) == AuthMode.PUBLIC)
							.permitAll();
					if (docsOn) {
						a.requestMatchers(HttpMethod.GET, DocsPaths.antPatterns()).permitAll();
					}
					a.anyRequest().authenticated();
				})
				.exceptionHandling(e -> e
						.authenticationEntryPoint((req, res, ex) -> writer.write(res, HttpStatus.UNAUTHORIZED,
								ErrorCode.UNAUTHORIZED, ErrorMessages.UNAUTHENTICATED))
						.accessDeniedHandler((req, res, ex) -> writer.write(res, HttpStatus.FORBIDDEN,
								ErrorCode.FORBIDDEN, ErrorMessages.ACCESS_DENIED)))
				.addFilterBefore(authentication, AnonymousAuthenticationFilter.class)
				.addFilterAfter(new TenantContextFilter(), AnonymousAuthenticationFilter.class)
				.addFilterAfter(new SubscriptionFilter(subscriptions, writer), AnonymousAuthenticationFilter.class)
				.cors(Customizer.withDefaults());
		return http.build();
	}

	/** Sem usuários em memória: evita a senha gerada do Spring. Login real chega na fatia 2. */
	@Bean
	UserDetailsService noUsers() {
		return username -> {
			throw new UsernameNotFoundException(username);
		};
	}

	/** CORS só para o site (WEB_ORIGIN), com cookies. */
	@Bean
	CorsConfigurationSource corsConfigurationSource(AppProperties props) {
		var config = new CorsConfiguration();
		config.setAllowedOrigins(List.of(OriginCheckFilter.normalize(props.webOrigin().toString())));
		config.setAllowCredentials(true);
		config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
		config.setAllowedHeaders(List.of("*"));
		return request -> OriginCheckFilter.isExempt(request.getRequestURI()) ? null : config;
	}
}
