package com.stagepass.service;

import com.stagepass.dto.AuthResponse;
import com.stagepass.dto.ChangePasswordRequest;
import com.stagepass.dto.LoginRequest;
import com.stagepass.dto.SignupRequest;
import com.stagepass.dto.UpdateProfileRequest;
import com.stagepass.dto.UserProfile;
import com.stagepass.exception.BadRequestException;
import com.stagepass.exception.ConflictException;
import com.stagepass.exception.TooManyRequestsException;
import com.stagepass.exception.UnauthorizedException;
import com.stagepass.model.AppUser;
import com.stagepass.notification.EmailService;
import com.stagepass.repository.UserRepository;
import com.stagepass.security.JwtService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Duration;
import java.util.Locale;
import java.util.UUID;

/** Sign-up, sign-in and profile management. Passwords are stored as BCrypt hashes only. */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    static final int MAX_FAILED_LOGINS = 5;
    static final Duration LOGIN_LOCKOUT = Duration.ofMinutes(15);
    private static final String INVALID_CREDENTIALS = "Incorrect email or password";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final StringRedisTemplate redis;
    private final EmailService emailService;
    private volatile String dummyHash;

    @Transactional
    public AuthResponse signup(SignupRequest request) {
        String email = normalizeEmail(request.email());
        if (userRepository.existsByEmail(email)) {
            throw new ConflictException("An account with this email already exists. Try signing in.", "EMAIL_TAKEN");
        }
        AppUser user = AppUser.builder()
                .email(email)
                .fullName(request.fullName().trim())
                .phone(blankToNull(request.phone()))
                .passwordHash(passwordEncoder.encode(request.password()))
                .build();
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            // Two sign-ups with the same email raced; the unique index on lower(email) picked one winner.
            throw new ConflictException("An account with this email already exists. Try signing in.", "EMAIL_TAKEN");
        }
        log.info("New account {}", user.getId());
        String welcomeName = user.getFullName();
        String welcomeEmail = user.getEmail();
        afterCommit(() -> emailService.sendWelcome(welcomeName, welcomeEmail));
        return authResponse(user);
    }

    public AuthResponse login(LoginRequest request) {
        String email = normalizeEmail(request.email());
        String failuresKey = RedisKeys.loginFailures(email);
        String failures = redis.opsForValue().get(failuresKey);
        if (failures != null && Long.parseLong(failures) >= MAX_FAILED_LOGINS) {
            Long ttl = redis.getExpire(failuresKey);
            throw new TooManyRequestsException("Too many failed sign-in attempts. Try again in a few minutes.",
                    ttl == null || ttl < 0 ? LOGIN_LOCKOUT.toSeconds() : ttl);
        }

        AppUser user = userRepository.findByEmail(email).orElse(null);
        // Always run a BCrypt comparison so response time does not reveal whether the email exists.
        String hash = user != null ? user.getPasswordHash() : dummyHash();
        boolean matches = passwordEncoder.matches(request.password(), hash);
        if (user == null || !matches) {
            Long count = redis.opsForValue().increment(failuresKey);
            if (count != null && count == 1) {
                redis.expire(failuresKey, LOGIN_LOCKOUT);
            }
            throw new UnauthorizedException(INVALID_CREDENTIALS);
        }
        redis.delete(failuresKey);
        return authResponse(user);
    }

    public UserProfile profile(UUID userId) {
        return toProfile(require(userId));
    }

    @Transactional
    public UserProfile updateProfile(UUID userId, UpdateProfileRequest request) {
        AppUser user = require(userId);
        user.setFullName(request.fullName().trim());
        user.setPhone(blankToNull(request.phone()));
        return toProfile(userRepository.saveAndFlush(user));
    }

    @Transactional
    public void changePassword(UUID userId, ChangePasswordRequest request) {
        AppUser user = require(userId);
        if (!passwordEncoder.matches(request.currentPassword(), user.getPasswordHash())) {
            throw new BadRequestException("Your current password is incorrect");
        }
        if (request.currentPassword().equals(request.newPassword())) {
            throw new BadRequestException("Choose a new password that is different from the current one");
        }
        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);
    }

    /** Loads the signed-in user; a token for a user that no longer exists is treated as signed out. */
    public AppUser require(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new UnauthorizedException("Your session has expired. Please sign in again."));
    }

    private AuthResponse authResponse(AppUser user) {
        JwtService.IssuedToken token = jwtService.issue(user);
        return new AuthResponse(token.token(), "Bearer", token.expiresAt(), toProfile(user));
    }

    static UserProfile toProfile(AppUser user) {
        return new UserProfile(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.getCreatedAt());
    }

    static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    /** Runs the action once the surrounding transaction commits, so a rolled-back sign-up never sends mail. */
    private static void afterCommit(Runnable action) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    action.run();
                }
            });
        } else {
            action.run();
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /** BCrypt hash of a random string, used to equalise timing for unknown emails. */
    private String dummyHash() {
        String hash = dummyHash;
        if (hash == null) {
            hash = passwordEncoder.encode(UUID.randomUUID().toString());
            dummyHash = hash;
        }
        return hash;
    }
}
