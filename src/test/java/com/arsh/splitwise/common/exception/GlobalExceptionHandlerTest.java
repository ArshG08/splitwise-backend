package com.arsh.splitwise.common.exception;

import com.arsh.splitwise.groups.controller.GroupController;
import com.arsh.splitwise.groups.service.GroupService;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private final GroupService groups = mock(GroupService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new GroupController(groups))
            .setControllerAdvice(handler).build();

    @Test
    void blankGroupNameReturnsFieldErrorBeforeCreation() throws Exception {
        mvc.perform(post("/api/v1/groups").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.error").value(org.hamcrest.Matchers.startsWith("name: ")));
        verifyNoInteractions(groups);
    }

    @Test
    void duplicateMembershipReturnsConflict() throws Exception {
        doThrow(new DuplicateMembershipException("Already active"))
                .when(groups).addMember(eq(7L), any());
        mvc.perform(post("/api/v1/groups/7/members").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"member@example.com\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.error").value("Already active"));
    }

    @Test
    void unexpectedFailureDoesNotExposeDetailsOrBecomeMembershipConflict() throws Exception {
        when(groups.getMyGroups()).thenThrow(new IllegalStateException("Internal database details"));
        mvc.perform(get("/api/v1/groups"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.status").value(500))
                .andExpect(jsonPath("$.timestamp").exists())
                .andExpect(jsonPath("$.error").value("An unexpected error occurred"))
                .andExpect(jsonPath("$.trace").doesNotExist());
    }

    @Test
    void authenticationFailuresRemainWithSpringSecurity() {
        var failure = new BadCredentialsException("Authentication failed");
        assertSame(failure, assertThrows(BadCredentialsException.class,
                () -> handler.handleUnexpected(failure)));
    }
}
