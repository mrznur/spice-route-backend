package com.spiceroute.feedback.menu;

import com.spiceroute.feedback.domain.BranchMenuItemOverride;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface BranchMenuItemOverrideRepository
        extends JpaRepository<BranchMenuItemOverride, UUID> {
    List<BranchMenuItemOverride> findByBranchIdAndMenuItemIdIn(
            UUID branchId, Collection<UUID> menuItemIds);
}
