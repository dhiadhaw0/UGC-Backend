package com.yougc.config;

import com.yougc.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Amorçage du premier administrateur (il n'existe aucune inscription ADMIN publique) :
 * créé au démarrage si ADMIN_EMAIL et ADMIN_PASSWORD sont définis et que le compte n'existe pas déjà.
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserService users;
    private final String email;
    private final String password;

    public AdminBootstrap(UserService users,
                          @Value("${yougc.admin.email:}") String email,
                          @Value("${yougc.admin.password:}") String password) {
        this.users = users;
        this.email = email;
        this.password = password;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (email.isBlank() || password.isBlank()) {
            return;
        }
        users.createAdminIfAbsent(email, password);
        log.info("Administrator account ensured for the configured ADMIN_EMAIL");
    }
}
