package com.fraud.engine.security;

import com.fraud.engine.config.FraudProperties;
import com.fraud.engine.persistence.Repositories.UserRepository;
import com.fraud.engine.persistence.UserEntity;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Crea gli utenti demo al primo avvio (password da variabili d'ambiente). */
@Component
public class UserSeeder implements ApplicationRunner {

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final FraudProperties props;

    public UserSeeder(UserRepository users, PasswordEncoder encoder, FraudProperties props) {
        this.users = users;
        this.encoder = encoder;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        seed("admin", props.security().adminPassword(), "ADMIN");
        seed("analyst", props.security().analystPassword(), "ANALYST");
    }

    private void seed(String username, String password, String role) {
        if (users.existsById(username)) {
            return;
        }
        UserEntity u = new UserEntity();
        u.username = username;
        u.passwordHash = encoder.encode(password);
        u.role = role;
        users.save(u);
    }
}
