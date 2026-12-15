package com.stagepass.service;

import com.stagepass.dto.AuthResponse;
import com.stagepass.dto.ChangePasswordRequest;
import com.stagepass.dto.LoginRequest;
import com.stagepass.dto.SignupRequest;
import com.stagepass.exception.BadRequestException;
import com.stagepass.exception.ConflictException;
import com.stagepass.exception.TooManyRequestsException;
import com.stagepass.exception.UnauthorizedException;
import com.stagepass.model.AppUser;
import com.stagepass.notification.EmailService;
import com.stagepass.repository.UserRepository;
import com.stagepass.security.JwtService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class UserServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private StringRedisTemplate redis;
    @Mock
    private ValueOperations<String, String> valueOps;
    @Mock
    private EmailService emailService;

    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);
    private UserService service;

    @BeforeEach
    void setUp() {
        when(redis.opsForValue()).thenReturn(valueOps);
        JwtService jwt = new JwtService("unit-test-secret-unit-test-secret-0123456789", 1, TestFixtures.CLOCK);
        service = new UserService(userRepository, encoder, jwt, redis, emailService);
        when(userRepository.saveAndFlush(any(AppUser.class))).thenAnswer(inv -> {
            AppUser u = inv.getArgument(0);
            if (u.getId() == null) {
                u.setId(UUID.randomUUID());
                u.setCreatedAt(TestFixtures.NOW);
            }
            return u;
        });
    }

    @Test
    void signupStoresABcryptHashAndNormalisedEmailAndReturnsAToken() {
        AuthResponse response = service.signup(new SignupRequest("  Asha Rao ", " Asha@Example.COM ", "secret123", ""));

        ArgumentCaptor<AppUser> saved = ArgumentCaptor.forClass(AppUser.class);
        verify(userRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getEmail()).isEqualTo("asha@example.com");
        assertThat(saved.getValue().getFullName()).isEqualTo("Asha Rao");
        assertThat(saved.getValue().getPhone()).isNull();
        assertThat(saved.getValue().getPasswordHash()).startsWith("$2a$").isNotEqualTo("secret123");
        assertThat(encoder.matches("secret123", saved.getValue().getPasswordHash())).isTrue();
        assertThat(response.token()).isNotBlank();
        assertThat(response.user().email()).isEqualTo("asha@example.com");
        verify(emailService).sendWelcome("Asha Rao", "asha@example.com");
    }

    @Test
    void duplicateEmailIsAConflict() {
        when(userRepository.existsByEmail("asha@example.com")).thenReturn(true);

        assertThatThrownBy(() -> service.signup(new SignupRequest("Asha", "ASHA@example.com", "secret123", null)))
                .isInstanceOf(ConflictException.class);
        verify(userRepository, never()).saveAndFlush(any());
    }

    @Test
    void loginWithCorrectPasswordClearsFailures() {
        when(userRepository.findByEmail("asha@example.com")).thenReturn(Optional.of(user("secret123")));

        AuthResponse response = service.login(new LoginRequest("Asha@example.com", "secret123"));

        assertThat(response.token()).isNotBlank();
        verify(redis).delete(RedisKeys.loginFailures("asha@example.com"));
    }

    @Test
    void wrongPasswordAndUnknownEmailGiveTheSameErrorAndCountFailures() {
        when(userRepository.findByEmail("asha@example.com")).thenReturn(Optional.of(user("secret123")));
        when(valueOps.increment(anyString())).thenReturn(1L);

        assertThatThrownBy(() -> service.login(new LoginRequest("asha@example.com", "wrong-pass1")))
                .isInstanceOf(UnauthorizedException.class).hasMessage("Incorrect email or password");
        assertThatThrownBy(() -> service.login(new LoginRequest("nobody@example.com", "whatever1")))
                .isInstanceOf(UnauthorizedException.class).hasMessage("Incorrect email or password");
        verify(redis).expire(RedisKeys.loginFailures("asha@example.com"), UserService.LOGIN_LOCKOUT);
    }

    @Test
    void tooManyFailuresLockTheAccountTemporarily() {
        when(valueOps.get(RedisKeys.loginFailures("asha@example.com")))
                .thenReturn(String.valueOf(UserService.MAX_FAILED_LOGINS));
        when(redis.getExpire(RedisKeys.loginFailures("asha@example.com"))).thenReturn(600L);

        assertThatThrownBy(() -> service.login(new LoginRequest("asha@example.com", "secret123")))
                .isInstanceOf(TooManyRequestsException.class)
                .satisfies(ex -> assertThat(((TooManyRequestsException) ex).getRetryAfterSeconds()).isEqualTo(600));
        verify(userRepository, never()).findByEmail(anyString());
    }

    @Test
    void changePasswordNeedsTheCurrentPassword() {
        AppUser user = user("secret123");
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThatThrownBy(() -> service.changePassword(user.getId(), new ChangePasswordRequest("nope", "newpass123")))
                .isInstanceOf(BadRequestException.class);

        service.changePassword(user.getId(), new ChangePasswordRequest("secret123", "newpass123"));
        assertThat(encoder.matches("newpass123", user.getPasswordHash())).isTrue();
    }

    private AppUser user(String password) {
        return AppUser.builder().id(UUID.randomUUID()).email("asha@example.com").fullName("Asha Rao")
                .passwordHash(encoder.encode(password)).createdAt(TestFixtures.NOW).updatedAt(TestFixtures.NOW).build();
    }
}
