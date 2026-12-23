package com.spiceroute.feedback.qr;

import com.spiceroute.feedback.domain.DiningTable;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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

    @Test
    void branchPdfStillGeneratesPdfWithQrCard() {
        QrService service = new QrService("https://example.com");
        DiningTable table = mock(DiningTable.class);
        when(table.getLabel()).thenReturn("Table 1");
        when(table.getQrToken()).thenReturn("test-token");

        byte[] pdf = service.branchPdf("SpiceRoute", "Main Branch", List.of(table));

        assertTrue(new String(pdf, StandardCharsets.ISO_8859_1).startsWith("%PDF-"));
    }
}
