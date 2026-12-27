package com.spiceroute.feedback.feedback;
import jakarta.validation.constraints.*;
public record SubmitFeedbackRequest(
 @NotBlank @Size(max=64) String qrToken,
 @NotNull @Min(1) @Max(5) Integer rating,
 @Size(max=1000) String comment,
 @Size(max=150) String customerName,
 @Pattern(regexp="^$|^[0-9+()\\- ]{6,30}$") String customerPhone,
 @Size(max=10) String language,
 Boolean anonymous,
 @NotBlank @Size(max=64) String sessionToken,
 @NotNull @Min(1) @Max(5) Integer foodRating, @Size(max=1000) String foodComment,
 @NotNull @Min(1) @Max(5) Integer serviceRating, @Size(max=1000) String serviceComment,
 @NotNull @Min(1) @Max(5) Integer ambienceRating, @Size(max=1000) String ambienceComment
) {
 public SubmitFeedbackRequest(String qrToken,Integer rating,String comment,String customerName,String customerPhone,String language,Boolean anonymous) {
  this(qrToken,rating,comment,customerName,customerPhone,language,anonymous,qrToken,null,null,null,null,null,null);
 }
}
