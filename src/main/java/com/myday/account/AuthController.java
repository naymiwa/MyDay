package com.myday.account;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 *   POST /api/auth/register   {"name", "email", "password"}  create an account and log in
 *   POST /api/auth/login      {"email", "password"}          log in
 *   POST /api/auth/logout                                    log out (see SecurityConfig)
 *   GET  /api/auth/me                                        the logged-in account, or 401
 *   PUT  /api/auth/me/avatar  {"avatar": "bunny"}            change the profile picture ("" = initial letter)
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record SignUp(
            @NotBlank(message = "Please enter your name.")
            @Size(max = 40, message = "Name is too long (max 40 characters).") String name,
            @NotBlank(message = "Please enter your email.")
            @Email(message = "Please enter a valid email.")
            @Size(max = 120, message = "Email is too long.") String email,
            @NotBlank(message = "Please choose a password.")
            @Size(min = 8, max = 72, message = "Password must be 8 to 72 characters.") String password) {
    }

    public record LogIn(
            @NotBlank(message = "Please enter your email.") String email,
            @NotBlank(message = "Please enter your password.") String password) {
    }

    public record Me(String name, String email, String avatar) {
        static Me of(Account a) {
            return new Me(a.getName(), a.getEmail(), a.getAvatar() == null ? "" : a.getAvatar());
        }
    }

    public record AvatarChoice(
            @Pattern(regexp = "|bunny|bear|squirrel|cat|chef|bow", message = "Unknown profile picture.") String avatar) {
    }

    /** After 8 wrong passwords for one email, wait 15 minutes (slows down password guessing). */
    private static final int MAX_FAILS = 8;
    private static final long LOCK_SECONDS = 15 * 60;
    private final Map<String, Fails> fails = new ConcurrentHashMap<>();

    private record Fails(int count, Instant since) {
    }

    private final AccountRepository accounts;
    private final PasswordEncoder encoder;
    private final AuthenticationManager authManager;
    private final SecurityContextRepository contexts;
    private final CurrentAccount current;

    public AuthController(AccountRepository accounts, PasswordEncoder encoder, AuthenticationManager authManager,
                          SecurityContextRepository contexts, CurrentAccount current) {
        this.accounts = accounts;
        this.encoder = encoder;
        this.authManager = authManager;
        this.contexts = contexts;
        this.current = current;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public Me register(@Valid @RequestBody SignUp body, HttpServletRequest request, HttpServletResponse response) {
        String email = normalize(body.email());
        if (accounts.existsByEmail(email)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "An account with this email already exists. Try logging in.");
        }
        Account account = accounts.save(new Account(email, body.name().trim(), encoder.encode(body.password())));
        startSession(authManager.authenticate(
                UsernamePasswordAuthenticationToken.unauthenticated(email, body.password())), request, response);
        return Me.of(account);
    }

    @PostMapping("/login")
    public Me login(@Valid @RequestBody LogIn body, HttpServletRequest request, HttpServletResponse response) {
        String email = normalize(body.email());
        Fails f = fails.get(email);
        if (f != null && f.count() >= MAX_FAILS && f.since().plusSeconds(LOCK_SECONDS).isAfter(Instant.now())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many wrong tries. Please wait 15 minutes.");
        }
        try {
            Authentication auth = authManager.authenticate(
                    UsernamePasswordAuthenticationToken.unauthenticated(email, body.password()));
            fails.remove(email);
            startSession(auth, request, response);
        } catch (AuthenticationException e) {
            fails.merge(email, new Fails(1, Instant.now()),
                    (old, one) -> old.since().plusSeconds(LOCK_SECONDS).isBefore(Instant.now())
                            ? one : new Fails(old.count() + 1, old.since()));
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Wrong email or password.");
        }
        return Me.of(current.get());
    }

    @GetMapping("/me")
    public Me me() {
        return Me.of(current.get());
    }

    @PutMapping("/me/avatar")
    public Me avatar(@Valid @RequestBody AvatarChoice body) {
        Account account = current.get();
        account.setAvatar(body.avatar() == null || body.avatar().isEmpty() ? null : body.avatar());
        return Me.of(accounts.save(account));
    }

    /** Saves the login in the session (and gives it a new id, so an old session id can't be reused). */
    private void startSession(Authentication auth, HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
    }

    private static String normalize(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Map<String, String>> invalid(MethodArgumentNotValidException e) {
        String msg = e.getBindingResult().getFieldErrors().stream()
                .findFirst().map(x -> x.getDefaultMessage()).orElse("Invalid data.");
        return ResponseEntity.badRequest().body(Map.of("message", msg));
    }

    @ExceptionHandler(ResponseStatusException.class)
    public ResponseEntity<Map<String, String>> status(ResponseStatusException e) {
        return ResponseEntity.status(e.getStatusCode()).body(Map.of("message", String.valueOf(e.getReason())));
    }
}
