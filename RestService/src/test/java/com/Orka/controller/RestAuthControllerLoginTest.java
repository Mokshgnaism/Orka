package com.Orka.controller;

import com.Orka.apiContract.generated.ProtoHttpResponse;
import com.Orka.controller.RestAuthController.LoginRequestDTO;
import com.Orka.controller.RestAuthController.RestAuthController;
import com.Orka.repository.UserRepository;
import com.Orka.user.User;
import com.Orka.util.JwtUtil;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCrypt;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RestAuthControllerLoginTest {

    private final UserRepository users = mock(UserRepository.class);
    private final JwtUtil jwtUtil = mock(JwtUtil.class);
    private final RestAuthController controller = new RestAuthController(users, jwtUtil);

    @BeforeEach
    void anonymous() {
        SecurityContextHolder.getContext().setAuthentication(new AnonymousAuthenticationToken(
                "key", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS")));
        User bob = User.builder().username("bob").email("bob@orka.test").password(BCrypt.hashpw("pw", BCrypt.gensalt(4))).build();
        when(users.findByEmail("bob@orka.test")).thenReturn(Optional.of(bob));
        when(users.findByUsername("bob")).thenReturn(Optional.of(bob));
        when(jwtUtil.getJwt(any(), any())).thenReturn("token");
    }

    @AfterEach
    void clear() {
        SecurityContextHolder.clearContext();
    }

    private static LoginRequestDTO login(String username, String email, String password) {
        LoginRequestDTO dto = new LoginRequestDTO();
        dto.username = username;
        dto.email = email;
        dto.password = password;
        return dto;
    }

    @Test
    void loginByEmailIssuesATokenCarryingTheStoredUsername() {
        ResponseEntity<ProtoHttpResponse> response = controller.login(null, login(null, "bob@orka.test", "pw"), null);

        assertThat(response.getStatusCode().value()).isEqualTo(200);
        verify(jwtUtil).getJwt("bob@orka.test", "bob");
    }

    @Test
    void loginByUsernameIssuesATokenCarryingTheStoredEmail() {
        controller.login(null, login("bob", null, "pw"), null);

        verify(jwtUtil).getJwt("bob@orka.test", "bob");
    }

    @Test
    void loginWithoutAPasswordIs400() {
        ResponseEntity<ProtoHttpResponse> response = controller.login(null, login("bob", null, null), null);

        assertThat(response.getStatusCode().value()).isEqualTo(400);
        verify(jwtUtil, never()).getJwt(any(), any());
    }
}
