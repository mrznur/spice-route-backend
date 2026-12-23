package com.spiceroute.feedback.qr;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.EncodeHintType;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel;
import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.DiningTable;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.Map;

@Service
public class QrService {

    private final String publicBaseUrl;
    private final QrPdfGenerator pdfGenerator;

    public QrService(
        @Value("${app.frontend-base-url:${FRONTEND_BASE_URL:http://localhost:3000}}")
        String publicBaseUrl
) {
    this.publicBaseUrl = publicBaseUrl.replaceAll("/+$", "");
    this.pdfGenerator = new QrPdfGenerator(this);
}
    /** The URL a customer lands on after scanning: {frontend}/f/{qrToken} */
    public String feedbackLink(String qrToken) {
        return publicBaseUrl + "/f/" + qrToken;
    }

    public byte[] png(String qrToken, int size) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(feedbackLink(qrToken), BarcodeFormat.QR_CODE, size, size,
                    Map.of(EncodeHintType.MARGIN, 1,
                            EncodeHintType.ERROR_CORRECTION, ErrorCorrectionLevel.M,
                            EncodeHintType.CHARACTER_SET, "UTF-8"));
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            MatrixToImageWriter.writeToStream(matrix, "PNG", out);
            return out.toByteArray();
        } catch (WriterException | IOException ex) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "Could not generate QR code");
        }
    }

    /** A4 QR-card PDF generation is delegated to the dedicated layout helper. */
    public byte[] branchPdf(String restaurantName, String branchName, List<DiningTable> tables) {
        return pdfGenerator.generate(restaurantName, branchName, tables);
    }
}
