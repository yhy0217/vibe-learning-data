package com.faire.shipping.fulfillment.persistence.redis

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.redis.FakeRedisClient
import com.faire.persistence.redis.RedisClientException
import com.faire.persistence.redis.SyncWrapperRedisClient
import io.opentracing.noop.NoopTracerFactory
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentInventorySyncPauseStoreTest {
    private val clock = TestClock(DateTime(2026, 12, 7, 12, 0, 0, DateTimeZone.UTC))
    private val fakeRedisClient = FakeRedisClient(clock)
    private val store = FulfillmentInventorySyncPauseStore(
        SyncWrapperRedisClient(fakeRedisClient, NoopTracerFactory.create()),
    )

    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()

    @Test
    fun `pause applies only to the paused brand until it is resumed`() {
        store.pause(brandToken)

        assertThat(store.isPaused(brandToken)).isTrue()
        assertThat(store.isPaused(otherBrandToken)).isFalse()

        store.resume(brandToken)

        assertThat(store.isPaused(brandToken)).isFalse()
    }

    @Test
    fun `pause expires on its own`() {
        store.pause(brandToken)

        clock.advance(Duration.ofHours(2).plusSeconds(1))

        assertThat(store.isPaused(brandToken)).isFalse()
    }

    @Test
    fun `brand is not paused when redis fails`() {
        store.pause(brandToken)
        fakeRedisClient.setClientException(RedisClientException("redis is down"))

        assertThat(store.isPaused(brandToken)).isFalse()
    }
}
