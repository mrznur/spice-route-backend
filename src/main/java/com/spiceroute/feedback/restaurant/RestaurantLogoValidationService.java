package com.spiceroute.feedback.restaurant;

import com.spiceroute.feedback.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

/** Validates uploaded logo files without owning restaurant persistence or access. */
final class RestaurantLogoValidationService {

    private static final long MAX_LOGO_SIZE = 2 * 1024 * 1024; // 2 MB
    private static final List<String> ALLOWED_MIME_TYPES = List.of(
            "image/png", "image/jpeg", "image/webp"
    );
    private static final List<String> ALLOWED_EXTENSIONS =
            List.of("png", "jpg", "jpeg", "webp");

    void validateLogoFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "No file uploaded");
        }
        if (file.getSize() > MAX_LOGO_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "File size exceeds 2 MB limit");
        }

        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_MIME_TYPES.contains(contentType)) {
            throw new ApiException(
                    HttpStatus.BAD_REQUEST,
                    "Unsupported file type. Only PNG, JPEG, and WebP are allowed"
            );
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename != null) {
            String extension = originalFilename
                    .substring(originalFilename.lastIndexOf('.') + 1)
                    .toLowerCase();
            if (!ALLOWED_EXTENSIONS.contains(extension)) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Unsupported file extension. Only PNG, JPEG, and WebP are allowed"
                );
            }
        }
    }

    void validateImageContent(byte[] imageBytes, String contentType)
            throws IOException {
        try (InputStream input = new ByteArrayInputStream(imageBytes)) {
            BufferedImage image = ImageIO.read(input);
            if (image == null) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Invalid or corrupted image file"
                );
            }

            String formatName = getImageFormatName(image, contentType);
            if (formatName == null) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Image format does not match declared type"
                );
            }
            if (image.getWidth() > 5000 || image.getHeight() > 5000) {
                throw new ApiException(
                        HttpStatus.BAD_REQUEST,
                        "Image dimensions too large (max 5000x5000)"
                );
            }
        }
    }

    private String getImageFormatName(BufferedImage image, String contentType) {
        return switch (contentType) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpeg";
            case "image/webp" -> "webp";
            default -> null;
        };
    }
}
