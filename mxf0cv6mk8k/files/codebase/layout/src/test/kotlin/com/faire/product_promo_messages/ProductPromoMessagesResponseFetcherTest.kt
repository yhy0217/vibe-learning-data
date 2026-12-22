package com.faire.product_promo_messages

import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.SessionData
import com.faire.core.session.SessionDataProvider
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.persistence.DbBrand
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.shipments.LayoutBrandShippingZoneFetcher
import com.faire.layout.toRetailerProto
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_detail_page.ProductPageRetailerFetcher
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Endpoint
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Labels
import com.faire.proto.data.ProductPromoMessagesResponse
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.BRAND_PROMOS)
@ExtendWith(TestMetricsExtension::class)
internal class ProductPromoMessagesResponseFetcherTest {
    private val productToken = Token.generate<PRODUCT>()
    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val retailer = LayoutRetailer(token = retailerToken.id, name = "Corner Shop")
    private val dbRetailer = mockk<DbRetailer>()
    private val transactor = mockk<Transactor>()
    private val replica = mockk<ReadSession>()
    private val primary = mockk<ReadSession>()
    private val wireAdapter = mockk<WireAdapter>()
    private val sessionData = mockk<SessionData>()
    private val sessionDataProvider = mockk<SessionDataProvider>()
    private val assembler = mockk<ProductPromoMessagesResponseAssembler>()
    private val shippingZones = mockk<LayoutBrandShippingZoneFetcher>()
    private val fetcher = ProductPromoMessagesResponseFetcher(
        productPromoMessagesResponseAssembler = assembler,
        sessionDataProvider = sessionDataProvider,
        transactor = transactor,
        wireAdapter = wireAdapter,
        retailerFetcher = ProductPageRetailerFetcher(transactor = transactor, wireAdapter = wireAdapter),
        brandShippingZoneFetcher = shippingZones,
    )

    @BeforeEach
    fun setUp() {
        mockkObject(ProductsQueries, BrandQueries, RetailerQueries)
        every { sessionDataProvider.getOrThrow() } returns sessionData
        every { sessionData.retailerToken } returns retailerToken
        var replicaReadComplete = false
        every { transactor.callReplicaReadOnly<Any>(any()) } answers {
            val result = firstArg<(ReadSession) -> Any>()(replica)
            replicaReadComplete = true
            result
        }
        every { transactor.callPrimaryReadOnly<LayoutRetailer?>(block = any()) } answers {
            check(replicaReadComplete)
            secondArg<(ReadSession) -> LayoutRetailer?>()(primary)
        }
        val product = mockk<DbProduct>()
        every { product.brandToken } returns brandToken
        every { product.madeInCountry } returns null
        val brand = DbBrand()
        every { ProductsQueries.findByToken(replica, productToken) } returns product
        every { BrandQueries.findByToken(replica, brandToken) } returns brand
        every { wireAdapter.toWire(brand) } returns LayoutBrand(token = brandToken.id)
        every { wireAdapter.toWire(dbRetailer) } returns retailer
        every { shippingZones.withMemoizedShippingZones<ProductPromoMessagesResponse>(any()) } answers {
            firstArg<() -> ProductPromoMessagesResponse>()()
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ProductsQueries, BrandQueries, RetailerQueries)
    }

    @Test
    fun `replica hit passes the retailer to the assembler without a primary read`() {
        every { RetailerQueries.findByTokenOrNull(replica, retailerToken) } returns dbRetailer

        assertAssembledWith(retailer.toRetailerProto())
        assertNoRetry()
    }

    @Test
    fun `replica miss passes the retailer recovered on primary to the assembler`() {
        every { RetailerQueries.findByTokenOrNull(replica, retailerToken) } returns null
        every { RetailerQueries.findByTokenOrNull(primary, retailerToken) } returns dbRetailer

        assertAssembledWith(retailer.toRetailerProto())
        assertRetry(recovered = true)
    }

    @Test
    fun `missing retailer on both reads still throws not found`() {
        every { RetailerQueries.findByTokenOrNull(replica, retailerToken) } returns null
        every { RetailerQueries.findByTokenOrNull(primary, retailerToken) } returns null

        assertThatThrownBy { fetcher.fetch(productToken, optionToken = null) }
            .isNotFound("No Retailer found with token of $retailerToken")
        assertRetry(recovered = false)
    }

    @Test
    fun `logged out requests skip retailer reads`() {
        every { sessionData.retailerToken } returns null

        assertAssembledWith(null)
        verify(exactly = 0) { RetailerQueries.findByTokenOrNull(any(), any<Token<RETAILER>>()) }
        assertNoRetry()
    }

    private fun assertAssembledWith(expectedRetailer: Retailer?) {
        val response = ProductPromoMessagesResponse()
        every {
            assembler.assemble(
                productToken = productToken,
                optionToken = null,
                sessionData = sessionData,
                retailer = expectedRetailer,
                brandToken = brandToken,
                brand = any(),
                productMadeInCountry = null,
            )
        } returns response

        assertThat(fetcher.fetch(productToken, optionToken = null)).isSameAs(response)
    }

    private fun assertRetry(recovered: Boolean) {
        verify(exactly = 1) { transactor.callPrimaryReadOnly<Any?>(any(), any()) }
        assertThatMetric(RetailerPrimaryRetryMetric)
            .withLabels(Labels.ENDPOINT withValue Endpoint.PRODUCT_PROMO_MESSAGES, Labels.RECOVERED withValue recovered)
            .hasCountOf(1)
    }

    private fun assertNoRetry() {
        verify(exactly = 0) { transactor.callPrimaryReadOnly<Any?>(any(), any()) }
        assertThatMetric(RetailerPrimaryRetryMetric)
            .withLabels(Labels.ENDPOINT.withAnyValue, Labels.RECOVERED.withAnyValue)
            .recordedNoMetrics()
    }
}
