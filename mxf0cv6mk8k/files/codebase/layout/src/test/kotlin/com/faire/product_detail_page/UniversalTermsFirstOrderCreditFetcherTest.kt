package com.faire.product_detail_page

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.universal_terms.InternalUniversalTermsFirstOrderEligibilityClient
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class UniversalTermsFirstOrderCreditFetcherTest {
    private val client = mockk<InternalUniversalTermsFirstOrderEligibilityClient>()
    private val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider>()
    private val cache = mockk<LoadingCacheClient<Token<RETAILER>, Any>>()
    private lateinit var loader: (Set<Token<RETAILER>>) -> Map<Token<RETAILER>, Any>

    private val retailerToken = Token.generate<RETAILER>()
    private val otherRetailerToken = Token.generate<RETAILER>()

    private lateinit var fetcher: UniversalTermsFirstOrderCreditFetcher

    @BeforeEach
    fun setUp() {
        every {
            redisOnlyCacheProvider.getRedisLoadingCache<Token<RETAILER>, Any>(
                cacheName = any(),
                expireAfter = any(),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                loader = any(),
                cacheSerializationPerformance = any(),
                productArea = any(),
                legacyKeyspaceSuffix = any(),
            )
        } answers {
            loader = arg(5)
            cache
        }
        every { cache.get(any()) } answers { loader(setOf(firstArg())).getValue(firstArg()) }
        every { client.getUniversalTermsFirstOrderCredit(any()) } returns null

        fetcher = UniversalTermsFirstOrderCreditFetcher(client, redisOnlyCacheProvider)
    }

    @Test
    fun `reads through a 15-minute V2 Redis cache`() {
        verify {
            redisOnlyCacheProvider.getRedisLoadingCache<Token<RETAILER>, Any>(
                cacheName = "PdpUniversalTermsFirstOrderCredit",
                expireAfter = Duration.ofMinutes(15),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                loader = any(),
                cacheSerializationPerformance = CacheSerializationPerformance.V2,
                productArea = ProductArea.PRODUCT_PAGE,
                legacyKeyspaceSuffix = any(),
            )
        }
    }

    @Test
    fun `returns the retailer's credit from the monolith`() {
        val credit = moneyOf(3_700_00L, CurrencyUnit.USD)
        every { client.getUniversalTermsFirstOrderCredit(retailerToken) } returns credit

        assertThat(fetcher.getAvailableCredit(retailerToken)).isEqualTo(credit)
    }

    @Test
    fun `loads an entry for every retailer, including those without credit`() {
        every { client.getUniversalTermsFirstOrderCredit(retailerToken) } returns moneyOf(1_00L, CurrencyUnit.USD)

        val loaded = loader(setOf(retailerToken, otherRetailerToken))

        assertThat(loaded.keys).containsExactlyInAnyOrder(retailerToken, otherRetailerToken)
        assertThat(fetcher.getAvailableCredit(otherRetailerToken)).isNull()
    }

    @Test
    fun `propagates a failed monolith call out of the loader so it is not cached`() {
        every { client.getUniversalTermsFirstOrderCredit(retailerToken) } throws IllegalStateException("timed out")

        assertThatThrownBy { loader(setOf(retailerToken)) }.isInstanceOf(IllegalStateException::class.java)
    }
}
