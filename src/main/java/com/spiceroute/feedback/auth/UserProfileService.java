package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.common.ApiException;
import com.spiceroute.feedback.domain.Restaurant;
import com.spiceroute.feedback.domain.User;
import com.spiceroute.feedback.domain.UserAvatar;
import com.spiceroute.feedback.restaurant.RestaurantRepository;
import com.spiceroute.feedback.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;

@Service
public class UserProfileService {
    private static final long MAX_AVATAR_SIZE = 2L * 1024 * 1024;

    private final UserRepository users;
    private final RestaurantRepository restaurants;
    private final UserAvatarRepository avatars;

    public UserProfileService(UserRepository users, RestaurantRepository restaurants, UserAvatarRepository avatars) {
        this.users = users;
        this.restaurants = restaurants;
        this.avatars = avatars;
    }

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile() {
        User user = currentUser();
        String restaurantName = user.getRestaurantId() == null
                ? null
                : restaurants.findById(user.getRestaurantId()).map(Restaurant::getName).orElse(null);

        return new UserProfileResponse(
                user.getId(), user.getName(), user.getEmail(), user.getRole(),
                user.getRestaurantId(), user.isActive(), user.getCreatedAt(),
                user.getPhone(), avatars.existsById(user.getId()), restaurantName,
                user.isEmailNotifications(), user.isPushNotifications(),
                user.isWeeklyReports(), user.isMarketingEmails()
        );
    }

    @Transactional
    public UserProfileResponse updateProfile(UpdateUserProfileRequest request) {
        User user = currentUser();
        user.setName(request.name().trim());
        String phone = request.phone() == null ? null : request.phone().trim();
        user.setPhone(phone == null || phone.isBlank() ? null : phone);
        return getProfile();
    }

    @Transactional
    public UserProfileResponse updateNotifications(NotificationPreferencesRequest request) {
        User user = currentUser();
        user.setEmailNotifications(request.emailNotifications());
        user.setPushNotifications(request.pushNotifications());
        user.setWeeklyReports(request.weeklyReports());
        user.setMarketingEmails(request.marketingEmails());
        return getProfile();
    }

    @Transactional
    public void uploadAvatar(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Choose an image to upload.");
        }
        if (file.getSize() > MAX_AVATAR_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Image must be 2 MB or smaller.");
        }

        String mimeType = file.getContentType();
        if (!"image/png".equals(mimeType) && !"image/jpeg".equals(mimeType)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Only PNG and JPEG images are supported.");
        }

        try {
            byte[] bytes = file.getBytes();
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null || image.getWidth() > 3000 || image.getHeight() > 3000) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Invalid image or dimensions exceed 3000x3000.");
            }

            User user = currentUser();
            String filename = file.getOriginalFilename();
            if (filename != null) {
                filename = filename.replace('\\', '/');
                filename = filename.substring(filename.lastIndexOf('/') + 1);
                filename = filename.replaceAll("[^A-Za-z0-9._-]", "_");
                if (filename.length() > 255) filename = filename.substring(filename.length() - 255);
            }
            UserAvatar avatar = avatars.findById(user.getId())
                    .orElseGet(() -> new UserAvatar(user.getId()));
            avatar.setData(bytes);
            avatar.setMimeType(mimeType);
            avatar.setFilename(filename == null || filename.isBlank() ? "avatar" : filename);
            avatar.setSize((long) bytes.length);
            avatars.save(avatar);
        } catch (IOException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Unable to read the uploaded image.");
        }
    }

    @Transactional
    public void removeAvatar() {
        avatars.deleteById(CurrentUser.get().userId());
    }

    @Transactional(readOnly = true)
    public AvatarData getAvatar() {
        UserAvatar avatar = avatars.findById(CurrentUser.get().userId())
                .orElseThrow(() -> new ApiException(
                        HttpStatus.NOT_FOUND,
                        "No profile picture has been uploaded."
                ));
        return new AvatarData(avatar.getData(), avatar.getMimeType());
    }

    private User currentUser() {
        return users.findById(CurrentUser.get().userId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "User not found."));
    }

    public record AvatarData(byte[] bytes, String mimeType) {}
}
