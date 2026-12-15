package com.stagepass.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stagepass.service.RedisKeys;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class HoldRateLimitInterceptorTest {

    @Mock
    private StringRedisTemplate redis;
    @SuppressWarnings("rawtypes")
    @Mock
    private RedisScript<List> script;

    private HoldRateLimitInterceptor interceptor;

    @BeforeEach
    void setUp() {
        StagePassProperties props = new StagePassProperties(
                new StagePassProperties.Cors(List.of("http://localhost:3000")),
                new StagePassProperties.Hold(300, 10),
                new StagePassProperties.Idempotency(24, 30),
                new StagePassProperties.RateLimit(true, 20),
                new StagePassProperties.Redis(false),
                new StagePassProperties.Seed(false));
        interceptor = new HoldRateLimitInterceptor(redis, script, props, new ObjectMapper().findAndRegisterModules());
    }

    @Test
    @SuppressWarnings("unchecked")
    void allowsRequestsWithinLimit() throws Exception {
        when(redis.execute(eq(script), anyList(), anyString())).thenReturn(List.of(5L, 42L));
        MockHttpServletRequest request = holdRequest();
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isTrue();
        assertThat(response.getHeader("X-RateLimit-Remaining")).isEqualTo("15");
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsWith429WhenSessionCounterExceedsLimit() throws Exception {
        when(redis.execute(eq(script), eq(List.of(RedisKeys.rateLimit("ip", "10.0.0.7"))), anyString()))
                .thenReturn(List.of(3L, 50L));
        when(redis.execute(eq(script), eq(List.of(RedisKeys.rateLimit("session", "bot-1"))), anyString()))
                .thenReturn(List.of(21L, 37L));
        MockHttpServletRequest request = holdRequest();
        request.addHeader(HoldRateLimitInterceptor.SESSION_HEADER, "bot-1");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(interceptor.preHandle(request, response, new Object())).isFalse();
        assertThat(response.getStatus()).isEqualTo(429);
        assertThat(response.getHeader("Retry-After")).isEqualTo("37");
        assertThat(response.getContentAsString()).contains("Too many seat-hold requests");
    }

    @Test
    @SuppressWarnings("unchecked")
    void failsOpenWhenRedisIsUnavailable() throws Exception {
        when(redis.execute(any(RedisScript.class), anyList(), anyString())).thenThrow(new RuntimeException("down"));

        assertThat(interceptor.preHandle(holdRequest(), new MockHttpServletResponse(), new Object())).isTrue();
    }

    private static MockHttpServletRequest holdRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/events/x/seats/hold");
        request.setRemoteAddr("10.0.0.7");
        return request;
    }
}
