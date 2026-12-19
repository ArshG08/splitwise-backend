package com.arsh.splitwise.auth.jwt;

import com.arsh.splitwise.auth.security.CustomUserDetails;
import com.arsh.splitwise.auth.security.CustomUserDetailsService;
import com.arsh.splitwise.user.entity.User;
import com.arsh.splitwise.user.entity.UserStatus;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Encoders;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import javax.crypto.SecretKey;
import java.util.Date;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class JwtAuthenticationFilterTest {
    private static final String EMAIL = "member@example.com";
    private final SecretKey key = Jwts.SIG.HS256.key().build();
    private final CustomUserDetailsService users = mock(CustomUserDetailsService.class);
    private JwtService jwt;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        var properties = new JwtProperties();
        properties.setSecret(Encoders.BASE64.encode(key.getEncoded()));
        properties.setExpiration(60000);
        jwt = new JwtService(properties);
        filter = new JwtAuthenticationFilter(jwt, users);
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private Authentication authenticate(String token) throws Exception {
        var request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        var chain = new org.springframework.mock.web.MockFilterChain();
        filter.doFilter(request, new MockHttpServletResponse(), chain);
        assertSame(request, chain.getRequest());
        return SecurityContextHolder.getContext().getAuthentication();
    }

    @ParameterizedTest
    @EnumSource(UserStatus.class)
    void onlyActiveUsersCanAuthenticate(UserStatus status) throws Exception {
        var user = new CustomUserDetails(User.builder().email(EMAIL).status(status).build());
        when(users.loadUserByUsername(EMAIL)).thenReturn(user);
        var authentication = authenticate(jwt.generateToken(EMAIL));
        if (status == UserStatus.ACTIVE) {
            assertTrue(authentication.isAuthenticated());
            assertSame(user, authentication.getPrincipal());
        } else {
            assertNull(authentication);
        }
    }

    @Test
    void rejectsExpiredAndIncompleteClaimsBeforeUserLookup() throws Exception {
        assertNull(authenticate(Jwts.builder().subject(EMAIL).expiration(new Date(0)).signWith(key).compact()));
        assertNull(authenticate(Jwts.builder().subject(EMAIL).signWith(key).compact()));
        assertNull(authenticate(Jwts.builder().expiration(new Date(System.currentTimeMillis() + 60000))
                .signWith(key).compact()));
        verifyNoInteractions(users);
    }

    @Test
    void rejectsInvalidSignaturesAndMalformedTokensBeforeUserLookup() throws Exception {
        String token = jwt.generateToken(EMAIL);
        int index = token.lastIndexOf('.') + 1;
        String changed = token.substring(0, index) + (token.charAt(index) == 'A' ? 'B' : 'A')
                + token.substring(index + 1);
        assertNull(authenticate(changed));
        assertNull(authenticate(token + "!"));
        assertNull(authenticate("invalid"));
        assertNull(authenticate(""));
        verifyNoInteractions(users);
    }

    @Test
    void missingUserCannotAuthenticate() throws Exception {
        when(users.loadUserByUsername(EMAIL)).thenThrow(new UsernameNotFoundException("Missing user"));
        assertNull(authenticate(jwt.generateToken(EMAIL)));
    }
}
