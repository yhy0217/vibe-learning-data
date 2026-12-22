package com.faire.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.LoadingCacheClient
import com.faire.core.cache.RedisOnlyCacheProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.universal_terms.InternalUniversalTermsFirstOrderEligibilityClient
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

@TagProductArea(ProductArea.BRAND_PAGE_HEADER)
internal class LayoutBrandPageUniversalTermsEligibilityCheckerTest {
    private val client = mockk<InternalUniversalTermsFirstOrderEligibilityClient>()
    private val redisOnlyCacheProvider = mockk<RedisOnlyCacheProvider>()
    private val cache = mockk<LoadingCacheClient<Any, Any>>()
    private lateinit var loader: (Set<Any>) -> Map<Any, Any>

    private val retailerToken = Token.generate<RETAILER>()
    private val brandToken = Token.generate<BRAND>()
    private val otherBrandToken = Token.generate<BRAND>()

    private lateinit var checker: LayoutBrandPageUniversalTermsEligibilityChecker

    @BeforeEach
    fun setUp() {
        every {
            redisOnlyCacheProvider.getRedisLoadingCache<Any, Any>(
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
        every { client.isUniversalTermsFirstOrderEligible(any(), any()) } returns false

        checker = LayoutBrandPageUniversalTermsEligibilityChecker(client, redisOnlyCacheProvider)
    }

    @Test
    fun `reads through a 15-minute V2 Redis cache`() {
        verify {
            redisOnlyCacheProvider.getRedisLoadingCache<Any, Any>(
                cacheName = "BrandPageUniversalTermsFirstOrderEligibility",
                expireAfter = Duration.ofMinutes(15),
                valueTypeLiteral = any(),
                compression = any(),
                serializerFactory = any(),
                loader = any(),
                cacheSerializationPerformance = CacheSerializationPerformance.V2,
                productArea = ProductArea.BRAND_PAGE_HEADER,
                legacyKeyspaceSuffix = any(),
            )
        }
    }

    @Test
    fun `answers per retailer and brand from the monolith`() {
        every { client.isUniversalTermsFirstOrderEligible(retailerToken, brandToken) } returns true

        assertThat(checker.isUniversalTermsFirstOrderEligible(retailerToken, brandToken)).isTrue()
        assertThat(checker.isUniversalTermsFirstOrderEligible(retailerToken, otherBrandToken)).isFalse()
    }

    @Test
    fun `propagates a failed monolith call out of the loader so it is not cached`() {
        var key: Any? = null
        every { cache.get(any()) } answers {
            key = firstArg()
            loader(setOf(firstArg())).getValue(firstArg())
        }
        checker.isUniversalTermsFirstOrderEligible(retailerToken, brandToken)
        every { client.isUniversalTermsFirstOrderEligible(retailerToken, brandToken) } throws
            IllegalStateException("timed out")

        assertThatThrownBy { loader(setOf(requireNotNull(key))) }.isInstanceOf(IllegalStateException::class.java)
    }

    @Test
    fun `treats a failed monolith call as not eligible`() {
        every { client.isUniversalTermsFirstOrderEligible(retailerToken, brandToken) } throws
            IllegalStateException("timed out")

        assertThat(checker.isUniversalTermsFirstOrderEligible(retailerToken, brandToken)).isFalse()
    }
}
