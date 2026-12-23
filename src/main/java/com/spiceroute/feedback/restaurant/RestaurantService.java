package com.spiceroute.feedback.restaurant;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

@Service
public class RestaurantService {

    private final RestaurantRepository restaurants;
    private final RestaurantLogoValidationService logoValidation;

    public RestaurantService(RestaurantRepository restaurants) {
        this.restaurants = restaurants;
        this.logoValidation = new RestaurantLogoValidationService();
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

        logoValidation.validateLogoFile(file);

        try {
            byte[] imageBytes = file.getBytes();

            // Validate image content by reading it
            logoValidation.validateImageContent(imageBytes, file.getContentType());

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
