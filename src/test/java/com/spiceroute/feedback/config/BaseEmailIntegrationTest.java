package com.spiceroute.feedback.config;

import com.icegreen.greenmail.configuration.GreenMailConfiguration;
import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

public abstract class BaseEmailIntegrationTest {

    private static final GreenMail GREEN_MAIL;

    static {
        ServerSetup setup = new ServerSetup(0, "localhost", "smtp");
        GreenMail mail = new GreenMail(new ServerSetup[]{setup})
                .withConfiguration(GreenMailConfiguration.aConfig()
                        .withUser("test", "test")
                        .withDisabledAuthentication());
        mail.start();
        GREEN_MAIL = mail;
    }

    @DynamicPropertySource
    static void registerMailProperties(DynamicPropertyRegistry registry) {
        int port = GREEN_MAIL.getSmtp().getPort();
        registry.add("spring.mail.host", () -> "localhost");
        registry.add("spring.mail.port", () -> port);
        registry.add("spring.mail.username", () -> "test");
        registry.add("spring.mail.password", () -> "test");
        registry.add("spring.mail.properties.mail.smtp.auth", () -> "true");
        registry.add("spring.mail.properties.mail.smtp.starttls.enable", () -> "false");
    }

    protected static GreenMail greenMail() {
        return GREEN_MAIL;
    }
}
