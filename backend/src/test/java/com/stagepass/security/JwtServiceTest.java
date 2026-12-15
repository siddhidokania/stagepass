package com.stagepass.security;

import com.stagepass.model.AppUser;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtServiceTest {

    private static final String SECRET = "unit-test-secret-unit-test-secret-0123456789";
    private static final Instant NOW = Instant.parse("2026-12-12T10:00:00Z");

    private final AppUser user = AppUser.builder().id(UUID.randomUUID()).email("asha@example.com").fullName("Asha")
            .build();

    @Test
    void issuedTokenVerifiesToTheSameUser() {
        JwtService jwt = new JwtService(SECRET, 24, Clock.fixed(NOW, ZoneOffset.UTC));
        JwtService.IssuedToken token = jwt.issue(user);

        assertThat(token.expiresAt()).isEqualTo(NOW.plusSeconds(24 * 3600));
        assertThat(jwt.verify(token.token())).contains(new AuthenticatedUser(user.getId(), "asha@example.com"));
    }

    @Test
    void expiredTamperedOrForeignTokensAreRejected() {
        String token = new JwtService(SECRET, 1, Clock.fixed(NOW, ZoneOffset.UTC)).issue(user).token();

        JwtService later = new JwtService(SECRET, 1, Clock.fixed(NOW.plusSeconds(7200), ZoneOffset.UTC));
        assertThat(later.verify(token)).isEmpty();

        JwtService sameTime = new JwtService(SECRET, 1, Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(sameTime.verify(token.substring(0, token.length() - 2) + "xx")).isEmpty();
        assertThat(sameTime.verify("not-a-jwt")).isEmpty();

        JwtService otherKey = new JwtService("another-secret-another-secret-0123456789", 1,
                Clock.fixed(NOW, ZoneOffset.UTC));
        assertThat(otherKey.verify(token)).isEmpty();
    }

    @Test
    void shortSecretsAreRefused() {
        assertThatThrownBy(() -> new JwtService("too-short", 1, Clock.systemUTC()))
                .isInstanceOf(IllegalStateException.class);
    }
}
