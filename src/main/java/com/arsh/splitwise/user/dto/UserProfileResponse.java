package com.arsh.splitwise.user.dto;

import com.arsh.splitwise.user.entity.UserStatus;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
public class UserProfileResponse {
    private Long id;
    private String name;
    private String email;
    private UserStatus status;
    private Boolean emailVerified;
    private LocalDateTime createdAt;
}
