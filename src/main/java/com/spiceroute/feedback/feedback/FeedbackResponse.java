package com.spiceroute.feedback.feedback;
import com.spiceroute.feedback.domain.Feedback;
import java.time.Instant;
import java.util.UUID;
public record FeedbackResponse(UUID id, UUID branchId, UUID tableId, String tableLabel,
 short rating, String comment, Short foodRating, String foodComment,
 Short serviceRating, String serviceComment, Short ambienceRating, String ambienceComment,
 String customerName, String customerPhone, boolean anonymous, String language, Instant createdAt) {
 public static FeedbackResponse from(Feedback f) {
  return new FeedbackResponse(f.getId(),f.getBranchId(),f.getTableId(),null,f.getRating(),f.getComment(),
   f.getFoodRating(),f.getFoodComment(),f.getServiceRating(),f.getServiceComment(),f.getAmbienceRating(),f.getAmbienceComment(),
   null,null,f.isAnonymous(),f.getLanguage(),f.getCreatedAt());
 }
 public static FeedbackResponse forDashboard(Feedback f,String label) {
  return new FeedbackResponse(f.getId(),f.getBranchId(),f.getTableId(),label,f.getRating(),f.getComment(),
   f.getFoodRating(),f.getFoodComment(),f.getServiceRating(),f.getServiceComment(),f.getAmbienceRating(),f.getAmbienceComment(),
   f.isAnonymous()?null:f.getCustomerName(),f.isAnonymous()?null:f.getCustomerPhone(),f.isAnonymous(),f.getLanguage(),f.getCreatedAt());
 }
}
