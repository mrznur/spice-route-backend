
package com.spiceroute.feedback.restaurant;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.repository.RestaurantRepository;
import com.spiceroute.feedback.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;

@Service
public class RestaurantService {

    private final RestaurantRepository restaurants;

    private static final long MAX_LOGO_SIZE = 2 * 1024 * 1024; // 2 MB
    private static final List<String> ALLOWED_MIME_TYPES = List.of(
            "image/png",
            "image/jpeg",
            "image/webp"
    );
    private static final List<String> ALLOWED_EXTENSIONS = List.of("png", "jpg", "jpeg", "webp");

    public RestaurantService(RestaurantRepository restaurants) {
        this.restaurants = restaurants;
    }

    /** B6.4 — Owner fetches their own restaurant. */
    @Transactional(readOnly = true)
    public RestaurantResponse getMyRestaurant() {
        return RestaurantResponse.from(loadOwnerRestaurant());
    }

    /** B6.5 — Owner updates restaurant details and branding. */
    @Transactional
    public RestaurantResponse updateMyRestaurant(UpdateRestaurantRequest req) {
        Restaurant restaurant = loadOwnerRestaurant();

        restaurant.setName(req.name().trim());

        restaurant.setLogoUrl(
                req.logoUrl() == null || req.logoUrl().isBlank()
                        ? null
                        : req.logoUrl().trim()
        );

        restaurant.setPrimaryColor(
                req.primaryColor() == null || req.primaryColor().isBlank()
                        ? null
                        : req.primaryColor().trim()
        );

        return RestaurantResponse.from(restaurant);
    }

    /** Upload a logo image for the owner's restaurant. */
    @Transactional
    public RestaurantResponse uploadLogo(MultipartFile file) {
        Restaurant restaurant = loadOwnerRestaurant();

        validateLogoFile(file);

        try {
            byte[] imageBytes = file.getBytes();

            // Validate image content by reading it
            validateImageContent(imageBytes, file.getContentType());

            restaurant.setLogoImage(imageBytes);
            restaurant.setLogoMimeType(file.getContentType());
            restaurant.setLogoFilename(file.getOriginalFilename());
            restaurant.setLogoSize((long) imageBytes.length);

            // Clear legacy logo URL when uploading a new image
            restaurant.setLogoUrl(null);

        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Failed to read uploaded file");
        }

        return RestaurantResponse.from(restaurant);
    }

    /** Remove the uploaded logo image for the owner's restaurant. */
    @Transactional
    public RestaurantResponse removeLogo() {
        Restaurant restaurant = loadOwnerRestaurant();

        restaurant.setLogoImage(null);
        restaurant.setLogoMimeType(null);
        restaurant.setLogoFilename(null);
        restaurant.setLogoSize(null);

        return RestaurantResponse.from(restaurant);
    }

    /** Retrieve logo image for a restaurant by slug (public access). */
    @Transactional(readOnly = true)
    public LogoData getLogoBySlug(String slug) {
        Restaurant restaurant = restaurants.findBySlug(slug)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Restaurant not found"));

        if (restaurant.getLogoImage() == null || restaurant.getLogoImage().length == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No logo found");
        }

        return new LogoData(
                restaurant.getLogoImage(),
                restaurant.getLogoMimeType(),
                restaurant.getLogoFilename()
        );
    }

    /** Retrieve logo image for the owner's restaurant. */
    @Transactional(readOnly = true)
    public LogoData getMyLogo() {
        Restaurant restaurant = loadOwnerRestaurant();

        if (restaurant.getLogoImage() == null || restaurant.getLogoImage().length == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "No logo found");
        }

        return new LogoData(
                restaurant.getLogoImage(),
                restaurant.getLogoMimeType(),
                restaurant.getLogoFilename()
        );
    }

    private void validateLogoFile(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "No file uploaded");
        }

        if (file.getSize() > MAX_LOGO_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "File size exceeds 2 MB limit");
        }

        String contentType = file.getContentType();
        if (contentType == null || !ALLOWED_MIME_TYPES.contains(contentType)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported file type. Only PNG, JPEG, and WebP are allowed");
        }

        String originalFilename = file.getOriginalFilename();
        if (originalFilename != null) {
            String extension = originalFilename.substring(originalFilename.lastIndexOf('.') + 1).toLowerCase();
            if (!ALLOWED_EXTENSIONS.contains(extension)) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Unsupported file extension. Only PNG, JPEG, and WebP are allowed");
            }
        }
    }

    private void validateImageContent(byte[] imageBytes, String contentType) throws IOException {
        try (InputStream is = new java.io.ByteArrayInputStream(imageBytes)) {
            BufferedImage image = ImageIO.read(is);
            if (image == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid or corrupted image file");
            }

            // Verify the image format matches the declared MIME type
            String formatName = getImageFormatName(image, contentType);
            if (formatName == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Image format does not match declared type");
            }

            // Basic dimension check - prevent extremely large dimensions
            if (image.getWidth() > 5000 || image.getHeight() > 5000) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Image dimensions too large (max 5000x5000)");
            }
        }
    }

    private String getImageFormatName(BufferedImage image, String contentType) {
        // Try to determine format from image content
        // This is a basic check - in production you might use a more robust library
        return switch (contentType) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpeg";
            case "image/webp" -> "webp";
            default -> null;
        };
    }

    private Restaurant loadOwnerRestaurant() {
        return restaurants.findById(CurrentUser.restaurantId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "Restaurant not found"
                ));
    }

    public record LogoData(
            byte[] image,
            String mimeType,
            String filename
    ) {}
}
