package com.spiceroute.feedback.config;

import com.icegreen.greenmail.configuration.GreenMailConfiguration;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.util.function.Supplier;

@Configuration
@Profile("test")
public class GreenMailConfig {

    private static final Supplier<GreenMail> GREEN_MAIL_SUPPLIER = () -> {
        ServerSetup setup = new ServerSetup(0, "localhost", "smtp");
        GreenMail mail = new GreenMail(new ServerSetup[]{setup})
                .withConfiguration(GreenMailConfiguration.aConfig()
                        .withUser("test", "test")
                        .withDisabledAuthentication());
        mail.start();
        return mail;
    };

    private static volatile GreenMail greenMailInstance;

    @DynamicPropertySource
    static void registerMailProperties(DynamicPropertyRegistry registry) {
        GreenMail mail = GREEN_MAIL_SUPPLIER.get();
        greenMailInstance = mail;
        int port = mail.getSmtp().getPort();
        registry.add("spring.mail.host", () -> "localhost");
        registry.add("spring.mail.port", () -> port);
        registry.add("spring.mail.username", () -> "test");
        registry.add("spring.mail.password", () -> "test");
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "true");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
    }

    @Bean(destroyMethod = "stop")
    GreenMail greenMail() {
        // Return the already-started instance
        return greenMailInstance;
    }
}