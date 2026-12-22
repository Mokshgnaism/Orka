package com.Orka.signin;

import com.Orka.repository.SignInCodeRepository;
import com.Orka.repository.UserRepository;
import com.Orka.user.User;
import com.Orka.util.JwtUtil;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.bcrypt.BCrypt;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Signing in with a code sent by email. Nothing here tells whether an address has an account until a code proves it is yours. */
@Service
public class SignInService {
    static final Duration CODE_LIFETIME = Duration.ofMinutes(10);
    static final Duration RESEND_AFTER = Duration.ofSeconds(60);
    static final int CODES_PER_HOUR = 5;
    static final int TRIES = 5;
    private static final Pattern EMAIL = Pattern.compile("[^\\s@<>,;:\"]+@[^\\s@<>,;:\"]+\\.[^\\s@<>,;:\".]+");
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{2,29}");

    private final SignInCodeRepository codes;
    private final UserRepository users;
    private final CodeMailer mailer;
    private final JwtUtil jwt;
    private final Clock clock;
    /** For all people behind one network address together; an office can be one. */
    private final int codesPerHourAndAddress;
    /** Only addresses here can create an account; empty for any. Existing accounts are not affected. */
    private final List<String> signUpDomains;
    private final SecureRandom random = new SecureRandom();

    @Autowired
    public SignInService(SignInCodeRepository codes, UserRepository users, CodeMailer mailer, JwtUtil jwt,
                         @Value("${orka.sign-up-domains:}") List<String> signUpDomains,
                         @Value("${orka.codes-per-hour-and-address:60}") int codesPerHourAndAddress) {
        this(codes, users, mailer, jwt, Clock.systemUTC(), signUpDomains, codesPerHourAndAddress);
    }

    SignInService(SignInCodeRepository codes, UserRepository users, CodeMailer mailer, JwtUtil jwt, Clock clock, List<String> signUpDomains, int codesPerHourAndAddress) {
        this.codesPerHourAndAddress = codesPerHourAndAddress;
        this.signUpDomains = signUpDomains.stream().map(domain -> domain.strip().toLowerCase(Locale.ROOT)).filter(domain -> !domain.isEmpty()).toList();
        this.codes = codes;
        this.users = users;
        this.mailer = mailer;
        this.jwt = jwt;
        this.clock = clock;
    }

    /** Emails a new code; an earlier one stops working. A failed email undoes everything, so it can be asked for again at once. */
    @Transactional
    public void sendCode(String givenEmail, String address) {
        String email = normalise(givenEmail);
        if (email.length() > 254 || !EMAIL.matcher(email).matches()) {
            throw new SignInException(HttpStatus.BAD_REQUEST, "That does not look like an email address.");
        }
        Instant now = clock.instant();
        Instant anHourAgo = now.minus(Duration.ofHours(1));
        List<SignInCode> recent = codes.findByEmailAndCreatedAtAfterOrderByCreatedAtDesc(email, anHourAgo);
        if (!recent.isEmpty() && recent.getFirst().getCreatedAt().plus(RESEND_AFTER).isAfter(now)) {
            throw new SignInException(HttpStatus.TOO_MANY_REQUESTS, "We just sent a code. Wait a minute before asking for another.");
        }
        if (recent.size() >= CODES_PER_HOUR || codes.countByRequestedFromAndCreatedAtAfter(address, anHourAgo) >= codesPerHourAndAddress) {
            throw new SignInException(HttpStatus.TOO_MANY_REQUESTS, "Too many codes were asked for. Try again in an hour.");
        }
        codes.deleteByCreatedAtBefore(now.minus(Duration.ofDays(1)));

        String code = "%06d".formatted(random.nextInt(1_000_000));
        SignInCode entry = new SignInCode();
        entry.setEmail(email);
        entry.setCodeHash(BCrypt.hashpw(code, BCrypt.gensalt()));
        entry.setRequestedFrom(address);
        entry.setCreatedAt(now);
        codes.save(entry);
        mailer.send(email, code);
    }

    /** Must commit when the code is wrong too, or wrong tries would not be counted. */
    @Transactional(noRollbackFor = SignInException.class)
    public SignedIn verify(String givenEmail, String givenCode) {
        String email = normalise(givenEmail);
        String code = givenCode == null ? "" : givenCode.replaceAll("\\s", "");
        SignInCode entry = codes.findFirstByEmailOrderByCreatedAtDesc(email).orElse(null);
        if (entry == null || entry.getUsedAt() != null || entry.getWrongTries() >= TRIES
                || entry.getCreatedAt().plus(CODE_LIFETIME).isBefore(clock.instant())) {
            throw new SignInException(HttpStatus.UNAUTHORIZED, "That code no longer works. Ask for a new one.");
        }
        if (!BCrypt.checkpw(code, entry.getCodeHash())) {
            entry.setWrongTries(entry.getWrongTries() + 1);
            throw new SignInException(HttpStatus.UNAUTHORIZED, entry.getWrongTries() >= TRIES
                    ? "That code is wrong too. Ask for a new one." : "That code is not right. Check the email and try again.");
        }
        entry.setUsedAt(clock.instant());
        User user = users.findFirstByEmailIgnoreCase(email).orElse(null);
        if (user == null) {
            // Said only now, to someone who has proved that the address is theirs.
            if (!signUpDomains.isEmpty() && !signUpDomains.contains(email.substring(email.lastIndexOf('@') + 1))) {
                throw new SignInException(HttpStatus.FORBIDDEN, "Only people with an address at " + String.join(" or ", signUpDomains) + " can create an account here.");
            }
            return new SignedIn(null, jwt.signUpTicket(email));
        }
        user.setEmailVerified(true);
        return new SignedIn(user, null);
    }

    /** The last step for a new address. Permissions use the username, so the person picks it. */
    @Transactional
    public User createAccount(String ticket, String givenUsername) {
        String email = ticket == null ? null : jwt.signUpEmail(ticket);
        if (email == null) {
            throw new SignInException(HttpStatus.UNAUTHORIZED, "That took too long. Sign in again.");
        }
        String username = givenUsername == null ? "" : givenUsername.trim();
        if (!USERNAME.matcher(username).matches()) {
            throw new SignInException(HttpStatus.BAD_REQUEST, "Use 3 to 30 letters, digits, dots, dashes or underscores, starting with a letter or digit.");
        }
        if (users.findFirstByEmailIgnoreCase(email).isPresent()) {
            throw new SignInException(HttpStatus.CONFLICT, "This address already has an account. Sign in again.");
        }
        if (users.existsByUsernameIgnoreCase(username)) {
            throw new SignInException(HttpStatus.CONFLICT, "That username is taken.");
        }
        try {
            return users.saveAndFlush(User.builder().username(username).email(email).emailVerified(true).taskEmails(true).build());
        } catch (DataIntegrityViolationException e) {
            throw new SignInException(HttpStatus.CONFLICT, "That username or address was just taken.");
        }
    }

    private static String normalise(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    /** Either a user, or a ticket to create one. */
    public record SignedIn(User user, String ticket) {
    }
}
