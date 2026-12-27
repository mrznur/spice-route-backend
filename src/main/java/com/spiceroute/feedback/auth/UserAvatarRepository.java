package com.spiceroute.feedback.auth;

import com.spiceroute.feedback.domain.UserAvatar;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface UserAvatarRepository extends JpaRepository<UserAvatar, UUID> {}
