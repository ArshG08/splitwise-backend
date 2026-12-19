package com.arsh.splitwise.user;

import com.arsh.splitwise.auth.security.CustomUserDetails;
import com.arsh.splitwise.common.exception.GlobalExceptionHandler;
import com.arsh.splitwise.user.controller.UserController;
import com.arsh.splitwise.user.dto.ChangePasswordRequest;
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.user.entity.UserStatus;
import com.arsh.splitwise.user.repository.UserRepository;
import com.arsh.splitwise.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class UserProfileTest {
    private final UserRepository users = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private final UserService service = new UserService(users, encoder);
    private final User user = User.builder().id(7L).name("Alex").email("alex@example.com")
            .status(UserStatus.ACTIVE).password(encoder.encode(UUID.randomUUID().toString())).build();
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(new CustomUserDetails(user), null, List.of()));
        when(users.findByIdForUpdate(7L)).thenReturn(Optional.of(user));
        mvc = MockMvcBuilders.standaloneSetup(new UserController(service))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void returnsOnlyOwnProfileWithoutCredentials() throws Exception {
        mvc.perform(get("/api/v1/users/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.email").value(user.getEmail()))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.passwordHash").doesNotExist());
        verifyNoInteractions(users);
    }

    @Test
    void nameUpdateCannotTargetAnotherAccountOrChangeEmail() throws Exception {
        mvc.perform(patch("/api/v1/users/me").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"id":9,"name":" Taylor ","email":"other@example.com"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Taylor"))
                .andExpect(jsonPath("$.email").value("alex@example.com"));
        verify(users).findByIdForUpdate(7L);
        verifyNoMoreInteractions(users);
    }

    @Test
    void rejectsBlankNameBeforeWriting() throws Exception {
        mvc.perform(patch("/api/v1/users/me").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"  \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(users);
    }

    @Test
    void rejectsBlankNewPasswordBeforeWriting() throws Exception {
        mvc.perform(patch("/api/v1/users/me/password").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + UUID.randomUUID() + "\",\"newPassword\":\" \"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(users);
    }

    @Test
    void verifiesCurrentPasswordAndStoresBcryptHash() {
        var request = new ChangePasswordRequest();
        request.setCurrentPassword(UUID.randomUUID().toString());
        request.setNewPassword(UUID.randomUUID().toString());
        user.setPassword(encoder.encode(request.getCurrentPassword()));
        service.changePassword(request);
        assertTrue(encoder.matches(request.getNewPassword(), user.getPassword()));
        assertFalse(encoder.matches(request.getCurrentPassword(), user.getPassword()));
    }

    @Test
    void incorrectCurrentPasswordLeavesHashUntouched() {
        String original = user.getPassword();
        var request = new ChangePasswordRequest();
        request.setCurrentPassword(UUID.randomUUID().toString());
        request.setNewPassword(UUID.randomUUID().toString());
        assertThrows(BadCredentialsException.class, () -> service.changePassword(request));
        assertSame(original, user.getPassword());
    }
}
