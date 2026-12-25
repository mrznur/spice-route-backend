package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

final class MenuItemImageValidationService {
    private static final long MAX_SIZE = 2L * 1024 * 1024;
    private static final Set<String> TYPES = Set.of("image/png", "image/jpeg");

    byte[] validateAndRead(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "No image file uploaded.");
        }
        if (file.getSize() > MAX_SIZE) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Menu item images must be 2 MB or smaller.");
        }
        String mimeType = file.getContentType();
        if (mimeType == null || !TYPES.contains(mimeType)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Only PNG and JPEG menu item images are supported.");
        }
        String filename = file.getOriginalFilename();
        if (filename == null || !filename.contains(".")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The image filename must have a PNG or JPG extension.");
        }
        String extension = filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        if (!(mimeType.equals("image/png") && extension.equals("png"))
                && !(mimeType.equals("image/jpeg") && Set.of("jpg", "jpeg").contains(extension))) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The image extension does not match its content type.");
        }
        try {
            byte[] bytes = file.getBytes();
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
            if (image == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "The uploaded file is not a valid PNG or JPEG image.");
            }
            if (image.getWidth() > 5000 || image.getHeight() > 5000) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "Menu item image dimensions must not exceed 5000x5000.");
            }
            String actualFormat = ImageIO.getImageReaders(ImageIO.createImageInputStream(
                    new ByteArrayInputStream(bytes))).hasNext() ? mimeType : null;
            if (actualFormat == null) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "The uploaded image format could not be verified.");
            }
            return bytes;
        } catch (IOException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "The uploaded image could not be read.");
        }
    }
}