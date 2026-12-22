package com.faire.brand.promos

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_PROMOS)
internal class CartsBrandPromoCollectionFilteringServiceDataLoaderTest {
    private val clock = mockk<Clock>()
    private val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider>()
    private val cache =
        mockk<LoadingCacheClient<Token<RETAILER>, Map<Token<BRAND_PROMO_COLLECTION>, DateTime?>>>(relaxed = true)

    private val now = DateTime.parse("2026-05-28T00:00:00Z")

    private lateinit var dataLoader: CartsBrandPromoCollectionFilteringServiceDataLoader

    @BeforeEach
    fun setUp() {
        every {
            redisOnlyCacheProvider.getRedisLoadingCache<Token<RETAILER>, Map<Token<BRAND_PROMO_COLLECTION>, DateTime?>>(
                cacheName = any(),
                expireAfter = any(),
                valueTypeLiteral = any(),
                loader = any(),
                cacheSerializationPerformance = any<CacheSerializationPerformance>(),
                productArea = ProductArea.BRAND_PROMOS,
            )
        } returns cache

        every { clock.currentDateTime() } returns now

        dataLoader = CartsBrandPromoCollectionFilteringServiceDataLoader(
            transactor = mockk(),
            clock = clock,
            redisOnlyCacheProvider = redisOnlyCacheProvider,
        )
    }

    @Test
    fun `returns collection tokens from cache when setting is enabled`() {
        val retailerToken = "r_test1".toToken<RETAILER>()
        val collection1 = "bpc_1".toToken<BRAND_PROMO_COLLECTION>()
        val collection2 = "bpc_2".toToken<BRAND_PROMO_COLLECTION>()

        every { cache.get(retailerToken) } returns mapOf(collection1 to null, collection2 to null)

        val result = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)

        assertThat(result).containsExactlyInAnyOrder(collection1, collection2)
    }

    @Test
    fun `drops collections whose expiresAt is at or before now`() {
        val retailerToken = "r_test_expiry".toToken<RETAILER>()
        val live = "bpc_live".toToken<BRAND_PROMO_COLLECTION>()
        val expired = "bpc_expired".toToken<BRAND_PROMO_COLLECTION>()

        every { cache.get(retailerToken) } returns mapOf(
            live to now.plusDays(1),
            expired to now.minusMinutes(1),
        )

        val result = dataLoader.getEligibleTargetedCollectionTokens(retailerToken)

        assertThat(result).containsExactly(live)
    }

    @Test
    fun `getTargetedCollectionTokensWithFutureExpiry keeps only non-null future expiries`() {
        val retailerToken = "r_test_future".toToken<RETAILER>()
        val future = "bpc_future".toToken<BRAND_PROMO_COLLECTION>()
        val nullExpiry = "bpc_null".toToken<BRAND_PROMO_COLLECTION>()
        val past = "bpc_past".toToken<BRAND_PROMO_COLLECTION>()

        every { cache.get(retailerToken) } returns mapOf(
            future to now.plusDays(1),
            nullExpiry to null,
            past to now.minusMinutes(1),
        )

        val result = dataLoader.getTargetedCollectionTokensWithFutureExpiry(retailerToken)

        assertThat(result).containsExactly(future)
    }

    @Test
    fun `getExpiryForCollection returns cached expiresAt`() {
        val retailerToken = "r_test_exp".toToken<RETAILER>()
        val collection = "bpc_exp".toToken<BRAND_PROMO_COLLECTION>()
        val expiry = now.plusHours(2)

        every { cache.get(retailerToken) } returns mapOf(collection to expiry)

        assertThat(dataLoader.getExpiryForCollection(retailerToken, collection)).isEqualTo(expiry)
    }

    @Test
    fun `getExpiryForCollection returns null for collections not in the cache`() {
        val retailerToken = "r_test_missing".toToken<RETAILER>()
        val cached = "bpc_cached".toToken<BRAND_PROMO_COLLECTION>()
        val absent = "bpc_absent".toToken<BRAND_PROMO_COLLECTION>()

        every { cache.get(retailerToken) } returns mapOf(cached to now.plusDays(1))

        assertThat(dataLoader.getExpiryForCollection(retailerToken, absent)).isNull()
    }

    @Test
    fun `invalidateForRetailer deletes cache entry`() {
        val retailerToken = "r_test3".toToken<RETAILER>()

        dataLoader.invalidateForRetailer(retailerToken)

        verify { cache.delete(retailerToken) }
    }

    @Test
    fun `cache is invalidated and subsequent get returns updated data`() {
        val retailerToken = "r_test4".toToken<RETAILER>()
        val collection1 = "bpc_10".toToken<BRAND_PROMO_COLLECTION>()
        val collection2 = "bpc_20".toToken<BRAND_PROMO_COLLECTION>()

        every { cache.get(retailerToken) } returns mapOf(collection1 to null)

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailerToken))
            .containsExactly(collection1)

        dataLoader.invalidateForRetailer(retailerToken)
        verify { cache.delete(retailerToken) }

        every { cache.get(retailerToken) } returns mapOf(collection1 to null, collection2 to null)

        assertThat(dataLoader.getEligibleTargetedCollectionTokens(retailerToken))
            .containsExactlyInAnyOrder(collection1, collection2)
    }
}
