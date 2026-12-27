package com.spiceroute.feedback.manager;
import java.util.List;
public record BranchBillHistoryPageResponse(List<BranchBillHistoryResponse> content, long totalElements,
 int totalPages, int page, int size) {}
