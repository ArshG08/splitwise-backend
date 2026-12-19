package com.arsh.splitwise.user.controller;

import com.arsh.splitwise.user.dto.ChangePasswordRequest;
import com.arsh.splitwise.user.dto.UpdateProfileRequest;
import com.arsh.splitwise.user.dto.UserProfileResponse;
import com.arsh.splitwise.user.service.UserService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/users/me")
@RequiredArgsConstructor
public class UserController {
    private final UserService userService;

    @GetMapping
    public UserProfileResponse getProfile() {
        return userService.getProfile();
    }

    @PatchMapping
    public UserProfileResponse updateProfile(@Valid @RequestBody UpdateProfileRequest request) {
        return userService.updateProfile(request);
    }

    @PatchMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void changePassword(@Valid @RequestBody ChangePasswordRequest request) {
        userService.changePassword(request);
    }
}
