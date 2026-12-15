package com.stagepass.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stagepass.dto.ApiError;
import com.stagepass.service.RedisKeys;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Redis fixed-window rate limiter for seat-hold requests (anti-scalper).
 * <p>
 * Every hold request increments {@code rate_limit:hold:ip:{clientIp}} and, when the client sends
 * {@code X-Session-Id}, also {@code rate_limit:hold:session:{sessionId}} using INCR + EXPIRE 60. When either
 * counter exceeds the configured limit (default 20/minute) the request is rejected with 429 Too Many Requests.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class HoldRateLimitInterceptor implements HandlerInterceptor {

    public static final String SESSION_HEADER = "X-Session-Id";
    private static final long WINDOW_SECONDS = 60;

    private final StringRedisTemplate redis;
    @SuppressWarnings("rawtypes")
    private final RedisScript<List> rateLimitScript;
    private final StagePassProperties properties;
    private final ObjectMapper objectMapper;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!properties.rateLimit().enabled() || !"POST".equalsIgnoreCase(request.getMethod())) {
            return true;
        }
        int limit = properties.rateLimit().holdRequestsPerMinute();

        List<String> keys = new ArrayList<>();
        keys.add(RedisKeys.rateLimit("ip", request.getRemoteAddr()));
        String sessionId = request.getHeader(SESSION_HEADER);
        if (sessionId != null && !sessionId.isBlank() && sessionId.length() <= 100) {
            keys.add(RedisKeys.rateLimit("session", sessionId.trim()));
        }

        long highestCount = 0;
        long retryAfter = 0;
        try {
            for (String key : keys) {
                List<?> result = redis.execute(rateLimitScript, List.of(key), String.valueOf(WINDOW_SECONDS));
                long count = ((Number) result.get(0)).longValue();
                long ttl = ((Number) result.get(1)).longValue();
                if (count > highestCount) {
                    highestCount = count;
                    retryAfter = ttl;
                }
            }
        } catch (RuntimeException e) {
            // Fail open: a Redis hiccup must not take ticket sales down. Seat locks still protect correctness.
            log.warn("Rate limiter unavailable, allowing request: {}", e.getMessage());
            return true;
        }

        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(Math.max(0, limit - highestCount)));
        if (highestCount <= limit) {
            return true;
        }

        long retry = Math.max(1, retryAfter);
        response.setHeader("Retry-After", String.valueOf(retry));
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiError body = new ApiError(Instant.now(), HttpStatus.TOO_MANY_REQUESTS.value(),
                HttpStatus.TOO_MANY_REQUESTS.getReasonPhrase(),
                "Too many seat-hold requests. Limit is " + limit + " per minute; retry in " + retry + "s.",
                request.getRequestURI(), Map.of("limit", limit, "retryAfterSeconds", retry), null);
        objectMapper.writeValue(response.getOutputStream(), body);
        return false;
    }
}
