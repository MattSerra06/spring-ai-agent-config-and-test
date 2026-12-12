package com.mattserra.agent;

import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;

@Configuration
@EnableConfigurationProperties(Accounts.Settings.class)
class Accounts {
    @ConfigurationProperties("app")
    record Settings(Map<String, String> users) {}

    @Bean
    InMemoryUserDetailsManager users(Settings settings) {
        if (settings.users() == null || settings.users().isEmpty()) {
            throw new IllegalStateException("Définissez APP_USERS_LOCAL pour créer le compte local.");
        }
        var encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
        var manager = new InMemoryUserDetailsManager();
        settings.users().forEach((name, password) -> {
            if (password.isBlank()) {
                throw new IllegalArgumentException("Mot de passe vide pour " + name);
            }
            manager.createUser(User.withUsername(name).password(encoder.encode(password)).roles("USER").build());
        });
        return manager;
    }
}
