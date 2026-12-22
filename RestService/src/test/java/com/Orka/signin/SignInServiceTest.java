package com.Orka.signin;

import com.Orka.repository.SignInCodeRepository;
import com.Orka.repository.UserRepository;
import com.Orka.user.User;
import com.Orka.util.JwtUtil;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SignInServiceTest {

    private final SignInCodeRepository codes = mock(SignInCodeRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final CodeMailer mailer = mock(CodeMailer.class);
    private final JwtUtil jwt = new JwtUtil("a-key-for-tests-that-is-long-enough-to-sign");
    private Instant now = Instant.parse("2026-12-22T10:00:00Z");
    private final Clock clock = new Clock() {
        public ZoneId getZone() { return ZoneOffset.UTC; }
        public Clock withZone(ZoneId zone) { return this; }
        public Instant instant() { return now; }
    };
    private final SignInService service = new SignInService(codes, users, mailer, jwt, clock, java.util.List.of(), 30);
    private final List<SignInCode> stored = new ArrayList<>();

    @BeforeEach
    void rememberCodes() {
        when(codes.save(any())).thenAnswer(call -> { stored.addFirst(call.getArgument(0)); return call.getArgument(0); });
        when(codes.findFirstByEmailOrderByCreatedAtDesc(anyString())).thenAnswer(call ->
                stored.stream().filter(code -> code.getEmail().equals(call.getArgument(0))).findFirst());
        when(codes.findByEmailAndCreatedAtAfterOrderByCreatedAtDesc(anyString(), any())).thenAnswer(call ->
                stored.stream().filter(code -> code.getEmail().equals(call.getArgument(0)) && code.getCreatedAt().isAfter(call.getArgument(1))).toList());
        when(users.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
    }

    private String askForCode(String email) {
        service.sendCode(email, "10.0.0.1");
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).send(eq(email.trim().toLowerCase()), code.capture());
        return code.getValue();
    }

    private static String wrong(String code) {
        return code.equals("000000") ? "000001" : "000000";
    }

    @Test
    void theEmailedCodeSignsInOnce() {
        User bob = User.builder().username("bob").email("Bob@orka.test").build();
        when(users.findFirstByEmailIgnoreCase("bob@orka.test")).thenReturn(Optional.of(bob));
        String code = askForCode("  BOB@orka.test ");

        assertThat(code).matches("\\d{6}");
        assertThat(stored.getFirst().getCodeHash()).doesNotContain(code);
        assertThat(service.verify("bob@Orka.test", code).user()).isSameAs(bob);
        assertThat(bob.isEmailVerified()).isTrue();
        assertThatThrownBy(() -> service.verify("bob@orka.test", code)).hasMessageContaining("no longer works");
    }

    @Test
    void afterFiveWrongTriesTheRightCodeStopsWorking() {
        String code = askForCode("bob@orka.test");
        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> service.verify("bob@orka.test", wrong(code))).isInstanceOf(SignInException.class);
        }
        assertThatThrownBy(() -> service.verify("bob@orka.test", code)).hasMessageContaining("no longer works");
    }

    @Test
    void aCodeExpiresAfterTenMinutes() {
        String code = askForCode("bob@orka.test");
        now = now.plus(Duration.ofMinutes(10)).plusSeconds(1);
        assertThatThrownBy(() -> service.verify("bob@orka.test", code)).hasMessageContaining("no longer works");
    }

    @Test
    void aNewCodeReplacesTheOldOneAndIsLimited() {
        String first = askForCode("bob@orka.test");
        assertThatThrownBy(() -> service.sendCode("bob@orka.test", "10.0.0.1")).hasMessageContaining("Wait a minute");
        for (int i = 0; i < 4; i++) {
            now = now.plusSeconds(61);
            askForCode("bob@orka.test");
        }
        String last = askForLatest();
        if (!first.equals(last)) {
            assertThatThrownBy(() -> service.verify("bob@orka.test", first)).isInstanceOf(SignInException.class);
        }
        now = now.plusSeconds(61);
        assertThatThrownBy(() -> service.sendCode("bob@orka.test", "10.0.0.1")).hasMessageContaining("in an hour");
    }

    private String askForLatest() {
        ArgumentCaptor<String> code = ArgumentCaptor.forClass(String.class);
        verify(mailer, atLeastOnce()).send(anyString(), code.capture());
        return code.getValue();
    }

    @Test
    void oneNetworkAddressCannotAskForUnlimitedCodes() {
        when(codes.countByRequestedFromAndCreatedAtAfter(eq("10.0.0.1"), any())).thenReturn(30L);
        assertThatThrownBy(() -> service.sendCode("someone@orka.test", "10.0.0.1")).hasMessageContaining("in an hour");
        verifyNoInteractions(mailer);
    }

    @Test
    void aNewAddressChoosesAUsernameWithItsTicket() {
        String ticket = service.verify("new@orka.test", askForCode("new@orka.test")).ticket();

        assertThat(jwt.getUsername(ticket)).isNull();
        User created = service.createAccount(ticket, " carol ");
        assertThat(created.getUsername()).isEqualTo("carol");
        assertThat(created.getEmail()).isEqualTo("new@orka.test");
        assertThat(created.isEmailVerified()).isTrue();
    }

    @Test
    void anAccountNeedsAProvenAddressAndAFreeValidUsername() {
        String ticket = jwt.signUpTicket("new@orka.test");
        when(users.existsByUsernameIgnoreCase("Bob")).thenReturn(true);

        assertThatThrownBy(() -> service.createAccount(ticket, "Bob")).hasMessageContaining("taken");
        assertThatThrownBy(() -> service.createAccount(ticket, "a b")).hasMessageContaining("3 to 30");
        assertThatThrownBy(() -> service.createAccount("made-up", "carol")).hasMessageContaining("Sign in again");
        // A session token is not a ticket.
        assertThatThrownBy(() -> service.createAccount(jwt.getJwt("x@orka.test", "x"), "carol")).hasMessageContaining("Sign in again");
        verify(users, never()).saveAndFlush(any());
    }

    @Test
    void somethingThatIsNoAddressIsRefusedBeforeAnythingIsSent() {
        for (String bad : new String[]{null, "", "bob", "bob@orka", "a@b.c, d@e.f", "a@b.c\nBcc: x@y.z"}) {
            assertThatThrownBy(() -> service.sendCode(bad, "10.0.0.1")).hasMessageContaining("email address");
        }
        verifyNoInteractions(mailer);
    }

    @Test
    void whereOnlySomeDomainsMaySignUpOthersAreToldSoAfterProvingTheirAddress() {
        SignInService closed = new SignInService(codes, users, mailer, jwt, clock, List.of("Orka.test", ""), 30);
        when(users.findFirstByEmailIgnoreCase(anyString())).thenReturn(Optional.empty());
        assertThat(closed.verify("new@orka.test", askForCode("new@orka.test")).ticket()).isNotBlank();
        assertThatThrownBy(() -> closed.verify("new@evil-orka.test", askForCode("new@evil-orka.test"))).hasMessageContaining("orka.test");
        // Whoever has an account already keeps it.
        when(users.findFirstByEmailIgnoreCase("old@other.test")).thenReturn(Optional.of(User.builder().username("old").email("old@other.test").build()));
        assertThat(closed.verify("old@other.test", askForCode("old@other.test")).user()).isNotNull();
    }
}
