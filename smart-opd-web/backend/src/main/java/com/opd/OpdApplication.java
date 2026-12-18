package com.opd;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

/** Entry point. Also creates the first ADMIN user on first start. */
@SpringBootApplication
@EnableJpaRepositories(considerNestedRepositories = true)
public class OpdApplication {
    private static final Logger log = LoggerFactory.getLogger(OpdApplication.class);

    public static void main(String[] args) {
        SpringApplication.run(OpdApplication.class, args);
    }

    @Bean
    CommandLineRunner seedAdmin(Repos.Users users, PasswordEncoder enc,
                                @Value("${ADMIN_USERNAME:admin}") String username,
                                @Value("${ADMIN_PASSWORD:}") String password) {
        return args -> {
            if (!users.findByRole(Models.Role.ADMIN).isEmpty()) return;
            String pw = password.isBlank() ? UUID.randomUUID().toString().substring(0, 12) : password;
            Models.User u = new Models.User();
            u.username = username;
            u.password = enc.encode(pw);
            u.fullName = "System Admin";
            u.role = Models.Role.ADMIN;
            users.save(u);
            if (password.isBlank()) log.warn("Admin created. username={} generated password={} (change it!)", username, pw);
            else log.info("Admin user '{}' created from ADMIN_PASSWORD.", username);
        };
    }
}
