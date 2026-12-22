package com.Orka.controller.RestAuthController;

import com.Orka.signin.SignInException;
import com.Orka.signin.SignInService;
import com.Orka.user.User;
import com.Orka.util.JwtUtil;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Map;

import static com.Orka.constant.Constant.JWT_COOKIE;

/** Email, then code, then (for a new address) a username. */
@RestController
@RequestMapping("/api/auth")
public class RestAuthController {
    private final SignInService signIn;
    private final JwtUtil jwtUtil;
    /** With HTTPS the cookie must never travel without it. */
    private final boolean secure;

    public RestAuthController(SignInService signIn, JwtUtil jwtUtil, @Value("${orka.url}") String orkaUrl) {
        this.secure = orkaUrl.startsWith("https:");
        this.signIn = signIn;
        this.jwtUtil = jwtUtil;
    }

    public record CodeRequest(String email) {
    }

    public record VerifyRequest(String email, String code) {
    }

    public record AccountRequest(String ticket, String username) {
    }

    @PostMapping("/code")
    public Map<String, Object> code(@RequestBody CodeRequest body, HttpServletRequest request) {
        signIn.sendCode(body.email(), request.getRemoteAddr());
        return Map.of("sent", true);
    }

    @PostMapping("/verify")
    public ResponseEntity<Map<String, Object>> verify(@RequestBody VerifyRequest body) {
        SignInService.SignedIn result = signIn.verify(body.email(), body.code());
        return result.user() == null ? ResponseEntity.ok(Map.of("ticket", result.ticket())) : signedIn(result.user());
    }

    @PostMapping("/account")
    public ResponseEntity<Map<String, Object>> account(@RequestBody AccountRequest body) {
        return signedIn(signIn.createAccount(body.ticket(), body.username()));
    }

    @PostMapping("/sign-out")
    public ResponseEntity<Map<String, Object>> signOut() {
        return ResponseEntity.ok().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).body(Map.of("signedOut", true));
    }

    @ExceptionHandler(SignInException.class)
    public ResponseEntity<Map<String, Object>> refused(SignInException e) {
        return ResponseEntity.status(e.status()).body(Map.of("error", e.getMessage()));
    }

    private ResponseEntity<Map<String, Object>> signedIn(User user) {
        String token = jwtUtil.getJwt(user.getEmail(), user.getUsername());
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookie(token, JwtUtil.SESSION))
                .body(Map.of("username", user.getUsername(), "email", user.getEmail()));
    }

    private String cookie(String value, Duration age) {
        return ResponseCookie.from(JWT_COOKIE, value).httpOnly(true).secure(secure).sameSite("Lax").path("/").maxAge(age).build().toString();
    }
}
