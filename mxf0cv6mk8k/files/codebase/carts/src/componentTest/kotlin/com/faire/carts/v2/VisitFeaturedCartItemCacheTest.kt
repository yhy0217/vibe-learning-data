package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.FakeBrandSessionData
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.time.TestClock
import com.faire.persistence.redis.FakeRedisClient
import com.faire.persistence.redis.RedisClientException
import com.faire.test.DefaultFaireTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit.HOURS
import java.util.concurrent.TimeUnit.MINUTES

private const val VISIT_ID = "s_session::1000"

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class VisitFeaturedCartItemCacheTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(FakeCaffeineProviderModule())
        }
    }

    @Inject
    private lateinit var visitFeaturedCartItemCache: VisitFeaturedCartItemCache

    @Inject
    private lateinit var redisClient: FakeRedisClient

    @Inject
    private lateinit var clock: TestClock

    private val retailerSession = FakeRetailerSessionData(retailerToken = Token.generate(), visitId = VISIT_ID)
    private val brandCartToken = Token.generate<BRAND_CART>()
    private val cartItemToken = Token.generate<CART_ITEM>()

    @Test
    fun `a stored item is read back in the same visit`() {
        val otherBrandCartToken = Token.generate<BRAND_CART>()
        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken))

        val cartItemTokens = visitFeaturedCartItemCache.get(retailerSession, listOf(brandCartToken, otherBrandCartToken))

        assertThat(cartItemTokens).containsExactlyEntriesOf(mapOf(brandCartToken to cartItemToken))
    }

    @Test
    fun `another visit does not see the stored item`() {
        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken))

        val cartItemTokens = visitFeaturedCartItemCache.get(retailerSession.copy(visitId = "s_session::2000"), listOf(brandCartToken))

        assertThat(cartItemTokens).isEmpty()
    }

    @Test
    fun `no item is stored without a visit`() {
        visitFeaturedCartItemCache.set(retailerSession.copy(visitId = null), mapOf(brandCartToken to cartItemToken))

        assertThat(visitFeaturedCartItemCache.get(retailerSession, listOf(brandCartToken))).isEmpty()
    }

    @Test
    fun `a non-retailer session neither stores nor reads an item`() {
        val brandSession = FakeBrandSessionData(brandToken = Token.generate(), visitId = VISIT_ID)
        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken))

        visitFeaturedCartItemCache.set(brandSession, mapOf(brandCartToken to Token.generate()))

        assertThat(visitFeaturedCartItemCache.get(brandSession, listOf(brandCartToken))).isEmpty()
        assertThat(visitFeaturedCartItemCache.get(retailerSession, listOf(brandCartToken))).containsEntry(brandCartToken, cartItemToken)
    }

    @Test
    fun `a missing item deletes the stored one`() {
        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken))

        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to null))

        assertThat(visitFeaturedCartItemCache.get(retailerSession, listOf(brandCartToken))).isEmpty()
    }

    @Test
    fun `a stored item expires four hours after the last write`() {
        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken))
        clock.advance(3, HOURS)
        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken))
        clock.advance(3, HOURS)

        assertThat(visitFeaturedCartItemCache.get(retailerSession, listOf(brandCartToken))).isNotEmpty()

        clock.advance(61, MINUTES)

        assertThat(visitFeaturedCartItemCache.get(retailerSession, listOf(brandCartToken))).isEmpty()
    }

    @Test
    fun `a Redis failure reads as a miss`() {
        visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken))
        redisClient.setClientException(RedisClientException("Redis is down", RuntimeException()))

        assertThatCode {
            assertThat(visitFeaturedCartItemCache.get(retailerSession, listOf(brandCartToken))).isEmpty()
        }.doesNotThrowAnyException()
    }

    @Test
    fun `a Redis failure does not fail writes`() {
        redisClient.setClientException(RedisClientException("Redis is down", RuntimeException()))

        assertThatCode {
            visitFeaturedCartItemCache.set(retailerSession, mapOf(brandCartToken to cartItemToken, Token.generate<BRAND_CART>() to null))
        }.doesNotThrowAnyException()
    }
}
