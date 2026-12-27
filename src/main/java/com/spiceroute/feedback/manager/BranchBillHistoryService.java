package com.spiceroute.feedback.manager;
import com.spiceroute.feedback.branch.BranchService;
import com.spiceroute.feedback.dining.BillHistoryProjection;
import com.spiceroute.feedback.dining.DiningBillRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;
@Service
public class BranchBillHistoryService {
 private final BranchService branches; private final DiningBillRepository bills;
 public BranchBillHistoryService(BranchService branches, DiningBillRepository bills) { this.branches=branches; this.bills=bills; }
 @Transactional(readOnly=true)
 public BranchBillHistoryPageResponse list(UUID branchId, int page, int size) {
  branches.requireAccessible(branchId);
  int safePage=Math.max(0,page); int safeSize=Math.max(1,Math.min(size,50));
  Page<BillHistoryProjection> result=bills.findBranchBillHistory(branchId,PageRequest.of(safePage,safeSize));
  return new BranchBillHistoryPageResponse(result.getContent().stream().map(row -> new BranchBillHistoryResponse(
   row.getBillId(),row.getBillNumber(),row.getTableLabel(),row.getSessionId(),row.getBillStatus(),
   row.getTotalBdt(),row.getCurrency(),row.getGeneratedAt(),row.getPaidAt(),row.getPaymentMethod(),
   row.getGatewayPaymentStatus(),row.getTransactionId(),row.getCashRecordedAt(),row.getRecordedByUserId(),
   row.getRecordedByName())).toList(),result.getTotalElements(),result.getTotalPages(),safePage,safeSize);
 }
}
