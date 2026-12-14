
package com.spiceroute.feedback.qr;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class QrServiceTest {

    @Test
    void feedbackLinkUsesFrontendBaseUrl() {
        QrService service = new QrService(
                "https://spice-route-frontend-peach.vercel.app/"
        );

        assertEquals(
                "https://spice-route-frontend-peach.vercel.app/f/test-token",
                service.feedbackLink("test-token")
        );
    }

    @Test
    void feedbackLinkRemovesTrailingSlashes() {
        QrService service = new QrService(
                "https://example.com///"
        );

        assertEquals(
                "https://example.com/f/test-token",
                service.feedbackLink("test-token")
        );
    }

    @Test
    void feedbackLinkSupportsLocalFrontendUrl() {
        QrService service = new QrService(
                "http://localhost:3000"
        );

        assertEquals(
                "http://localhost:3000/f/test-token",
                service.feedbackLink("test-token")
        );
    }
}
