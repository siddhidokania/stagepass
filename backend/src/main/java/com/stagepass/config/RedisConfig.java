package com.stagepass.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;

@Configuration
public class RedisConfig {

    /**
     * Compare-and-delete: only delete the lock if it is still owned by the given session.
     * Prevents a client from releasing a seat that has since been re-locked by somebody else.
     */
    public static final String COMPARE_AND_DELETE_LUA = """
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """;

    /**
     * Fixed-window rate limiter: INCR the counter and set EXPIRE on the first hit of the window.
     * Executed as one script so a crash between INCR and EXPIRE can never leave an immortal counter.
     * Returns {count, ttlSeconds}.
     */
    public static final String RATE_LIMIT_LUA = """
            local current = redis.call('INCR', KEYS[1])
            if current == 1 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
            end
            local ttl = redis.call('TTL', KEYS[1])
            if ttl < 0 then
                redis.call('EXPIRE', KEYS[1], ARGV[1])
                ttl = tonumber(ARGV[1])
            end
            return {current, ttl}
            """;

    @Bean
    public RedisScript<Long> compareAndDeleteScript() {
        return new DefaultRedisScript<>(COMPARE_AND_DELETE_LUA, Long.class);
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Bean
    public RedisScript<java.util.List> rateLimitScript() {
        return new DefaultRedisScript<>(RATE_LIMIT_LUA, java.util.List.class);
    }

    @Bean
    public StringRedisTemplate stringRedisTemplate(RedisConnectionFactory connectionFactory) {
        return new StringRedisTemplate(connectionFactory);
    }

    @Bean
    public RedisMessageListenerContainer redisMessageListenerContainer(RedisConnectionFactory connectionFactory) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(connectionFactory);
        return container;
    }
}
