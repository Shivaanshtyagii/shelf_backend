package com.shelf.community;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.bind.annotation.RestController;

@Configuration(proxyBeanMethods=false)
@EnableAutoConfiguration(exclude = org.springframework.boot.session.jdbc.autoconfigure.JdbcSessionAutoConfiguration.class)
@Import({CommunityProcess.MessageApi.class, CommunityProcess.RatingApi.class})
public class CommunityProcess {
    public static void main(String[] args) {
        SpringApplication.run(CommunityProcess.class,args);
    }
    @Bean
    InMemoryUserDetailsManager serviceIdentity(Environment environment) {
        String service = environment.getRequiredProperty("shelf.service");
        if (!service.equals("messaging") && !service.equals("ratings")) throw new IllegalStateException("Unknown service.");
        String secret = environment.getRequiredProperty("SHELF_COMMUNITY_SECRET");
        if(secret.isBlank()) throw new IllegalStateException("Missing service secret.");
        return new InMemoryUserDetailsManager(User.withUsername("shelf").password("{noop}"+secret).roles("GATEWAY").build());
    }
    @Bean
    SecurityFilterChain internalSecurity(HttpSecurity http) {
        return http.csrf(csrf -> csrf.disable()).sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(a -> a.anyRequest().hasRole("GATEWAY")).httpBasic(b -> {}).build();
    }
    @RestController
    @ConditionalOnProperty(name="shelf.service",havingValue="messaging")
    static class MessageApi extends MessageStore {
        MessageApi(JdbcTemplate db) { super(db); }
    }
    @RestController
    @ConditionalOnProperty(name="shelf.service",havingValue="ratings")
    static class RatingApi extends RatingStore {
        RatingApi(JdbcTemplate db) { super(db); }
    }
}
