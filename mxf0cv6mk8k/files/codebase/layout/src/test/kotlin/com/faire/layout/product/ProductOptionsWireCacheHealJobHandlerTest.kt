package com.faire.layout.product

import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.UncachedWireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.cache.backfill.BaseWireCacheBackfill
import com.faire.core.cache.backfill.WireCacheBackfillParameters
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.DbEntity
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.LayoutProductOption
import com.faire.proto.data.Product
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductOptionsWireCacheHealJobHandlerTest {
    private val baseWireCacheBackfill = mockk<BaseWireCacheBackfill>()
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>(relaxed = true)
    private val uncachedWireAdapter = mockk<UncachedWireAdapter>()
    private val wireCache = mockk<WireCache>()
    private val refreshedEntities = mutableListOf<List<DbEntity>>()

    private val handler = ProductOptionsWireCacheHealJobHandler(
        baseWireCacheBackfill = baseWireCacheBackfill,
        transactor = transactor,
        uncachedWireAdapter = uncachedWireAdapter,
        wireCache = wireCache,
    )

    private val productToken = Token.generate<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val dbProduct = mockk<DbProduct>()

    @BeforeEach
    fun setUp() {
        mockkObject(ProductsQueries)
        refreshedEntities.clear()

        every { transactor.callPrimaryReadOnly<Any?>(any(), any()) } answers {
            secondArg<(ReadSession) -> Any?>()(session)
        }
        every { ProductsQueries.findByTokenOrNull(session, productToken) } returns dbProduct
        every {
            baseWireCacheBackfill.cacheEntities(
                any<BackfillConfig<WireCacheBackfillParameters>>(),
                DbProduct::class.java as Class<DbEntity>,
                any(),
            )
        } answers {
            refreshedEntities.add(thirdArg<(ReadSession) -> List<DbEntity>>()(session))
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductsQueries)
    }

    @Test
    fun `forces wire cache refresh when cached option state differs from primary`() {
        val sqlProduct = LayoutProduct(
            token = productToken.id,
            options = listOf(LayoutProductOption(token = optionToken.id, state = Product.State.FOR_SALE)),
        )
        val staleCachedProduct = LayoutProduct(
            token = productToken.id,
            options = listOf(LayoutProductOption(token = optionToken.id, state = Product.State.SALES_PAUSED)),
        )
        every { uncachedWireAdapter.toWire(dbProduct) } returns sqlProduct
        every {
            wireCache.getEntity(
                DbProduct.WIRE_CACHE_NAME,
                DbProduct::class.java,
                LayoutProduct.ADAPTER,
                productToken.id,
            )
        } returns staleCachedProduct

        val result = handler.handle(ProductOptionsWireCacheHealJob(productToken = productToken.id))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(refreshedEntities).containsExactly(listOf(dbProduct))
    }

    @Test
    fun `skips refresh when cached product already matches primary`() {
        val matchingProduct = LayoutProduct(
            token = productToken.id,
            options = listOf(LayoutProductOption(token = optionToken.id, state = Product.State.FOR_SALE)),
        )
        every { uncachedWireAdapter.toWire(dbProduct) } returns matchingProduct
        every {
            wireCache.getEntity(
                DbProduct.WIRE_CACHE_NAME,
                DbProduct::class.java,
                LayoutProduct.ADAPTER,
                productToken.id,
            )
        } returns matchingProduct

        val result = handler.handle(ProductOptionsWireCacheHealJob(productToken = productToken.id))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(refreshedEntities).isEmpty()
    }
}
