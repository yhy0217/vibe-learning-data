package com.faire.carts.filter_sections.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequestFixture
import com.faire.carts.filter_sections.cache.CartFilterSectionsCache
import com.faire.carts.persistence.Cursor
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.EncodedCursor
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.time.TestClock
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.FilterSection
import com.faire.test.DefaultFaireTestModule
import com.google.gson.Gson
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class CachedFilterSectionsProducerTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(DefaultFaireTestModule(installGsonTypeAdaptersModule = true))
            install(FakeCaffeineProviderModule())
            install(FakeMysqlModule)
        }
    }

    @Inject
    private lateinit var cartFilterSectionsCache: CartFilterSectionsCache

    @Inject
    private lateinit var cachedFilterSectionsProducer: CachedFilterSectionsProducer

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var clock: TestClock

    private lateinit var cursor: String

    private lateinit var validatedGetCartRequest: ValidatedGetCartRequest

    @BeforeEach
    fun setup() {
        cursor = EncodedCursor.encode(
            gson = gson,
            cursor = Cursor(
                token = Token.generate(),
                lastUpdatedByRetailerAt = clock.currentDateTime().minusDays(1),
                paginationId = "uuid",
            ),
        ).value
        validatedGetCartRequest = ValidatedGetCartRequestFixture.create(
            maxResults = 1,
            cursor = cursor,
        )
        cartFilterSectionsCache.set(validatedGetCartRequest.cartToken, cursor, listOf(FilterSection(displayName = "test")))
    }

    @Test
    fun `produce returns cache miss when retrieval params is not PaginatedFilteredBrandCartRetrievalParams`() {
        val brandTokensRequest = ValidatedGetCartRequestFixture.create(
            brandTokens = listOf(Token.generate<BRAND>().id),
        )

        val result = cachedFilterSectionsProducer.produce(
            validatedGetCartRequest = brandTokensRequest,
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.filterSections).isEmpty()
        assertThat(result.shouldComputeAggregations).isTrue()
    }

    @Test
    fun `produce returns cache miss when cursor is null`() {
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(
            maxResults = 1,
            cursor = null,
        )

        val result = cachedFilterSectionsProducer.produce(
            validatedGetCartRequest = validatedGetCartRequest,
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.filterSections).isEmpty()
        assertThat(result.shouldComputeAggregations).isTrue()
    }

    @Test
    fun `produce returns cache miss when cursor is invalid`() {
        val validatedGetCartRequest = ValidatedGetCartRequestFixture.create(
            maxResults = 1,
            cursor = "invalid-cursor",
        )

        val result = cachedFilterSectionsProducer.produce(
            validatedGetCartRequest = validatedGetCartRequest,
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.filterSections).isEmpty()
        assertThat(result.shouldComputeAggregations).isTrue()
    }

    @Test
    fun `produce returns cache miss when cache returns null`() {
        // expire cache entry
        clock.advance(11, TimeUnit.MINUTES)

        val result = cachedFilterSectionsProducer.produce(
            validatedGetCartRequest = validatedGetCartRequest,
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.filterSections).isEmpty()
        assertThat(result.shouldComputeAggregations).isTrue()
    }

    @Test
    fun `produce returns cached filter sections when cache hit occurs`() {
        val result = cachedFilterSectionsProducer.produce(
            validatedGetCartRequest = validatedGetCartRequest,
            isOnSaleCartPrioritizationEnabled = false,
        )

        assertThat(result.filterSections.single().displayName).isEqualTo("test")
        assertThat(result.shouldComputeAggregations).isFalse()
    }

    @Test
    fun `produce isolates cached filter sections by on-sale prioritization variant`() {
        val resultForEnabled = cachedFilterSectionsProducer.produce(
            validatedGetCartRequest = validatedGetCartRequest,
            isOnSaleCartPrioritizationEnabled = true,
        )

        assertThat(resultForEnabled.filterSections).isEmpty()
        assertThat(resultForEnabled.shouldComputeAggregations).isTrue()
    }
}
