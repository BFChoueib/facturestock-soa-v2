package com.choueib.facturestock.invoice.config;

import com.choueib.facturestock.invoice.domain.AppUser;
import com.choueib.facturestock.invoice.repository.AppUserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Creates the login account from ADMIN_USERNAME / ADMIN_PASSWORD at startup. */
@Component
public class AdminSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);

    private final AppUserRepository appUserRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminUsername;
    private final String adminPassword;

    public AdminSeeder(AppUserRepository appUserRepository,
                       PasswordEncoder passwordEncoder,
                       @Value("${app.admin.username:admin}") String adminUsername,
                       @Value("${app.admin.password:}") String adminPassword) {
        this.appUserRepository = appUserRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminUsername = adminUsername;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!StringUtils.hasText(adminPassword)) {
            log.warn("ADMIN_PASSWORD is blank: no administrator account was created");
            return;
        }
        if (appUserRepository.existsByUsername(adminUsername)) {
            log.info("Administrator {} already exists", adminUsername);
            return;
        }
        appUserRepository.save(new AppUser(adminUsername, passwordEncoder.encode(adminPassword)));
        log.info("Created administrator {}", adminUsername);
    }
}
