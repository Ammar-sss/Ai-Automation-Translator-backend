package com.just.AiAutomationTranslater.translatorservice.config;

import io.lettuce.core.ClientOptions;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class RedisClientConfigTest {

    @Test
    void disconnectedCommandsAreRejectedInsteadOfQueued() {
        ClientOptions.Builder options = ClientOptions.builder();

        new RedisClientConfig().failFastOnRedisDisconnect().customize(options);

        assertThat(options.build().getDisconnectedBehavior())
                .isEqualTo(ClientOptions.DisconnectedBehavior.REJECT_COMMANDS);
    }
}
