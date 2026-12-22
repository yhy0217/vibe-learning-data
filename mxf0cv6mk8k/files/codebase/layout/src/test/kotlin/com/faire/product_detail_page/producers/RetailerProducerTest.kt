package com.faire.product_detail_page.producers

import com.faire.address.getMemberCountries
import com.faire.api.isNotFound
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.FakeCaffeineProvider
import com.faire.core.cache.WireAdapter
import com.faire.core.env.FakeEnv
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.core.session.SessionData
import com.faire.layout.persistence.BrandOrderQueries
import com.faire.layout.persistence.DbRetailer
import com.faire.layout.persistence.RetailerQueries
import com.faire.layout.shipments.InternationalShippingAndDutiesCountries
import com.faire.layout.shipments.LayoutRetailerHasInternationalOrdersCache
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_detail_page.ProductPageRetailerFetcher
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Endpoint
import com.faire.product_detail_page.metrics.RetailerPrimaryRetryMetric.Labels
import com.faire.proto.data.CountryGroup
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

@TagProductArea(ProductArea.LAYOUT_SERVICE)
@ExtendWith(TestMetricsExtension::class)
internal class RetailerProducerTest {
    private val transactor = mockk<Transactor>()
    private val replica = mockk<ReadSession>()
    private val primary = mockk<ReadSession>()
    private val wireAdapter = mockk<WireAdapter>()
    private val sessionData = mockk<SessionData>()

    private val producer = RetailerProducer(transactor, ProductPageRetailerFetcher(transactor, wireAdapter))

    private val retailerToken = Token.generate<RETAILER>()
    private var replicaReadComplete = false

    @BeforeEach
    fun setUp() {
        mockkObject(RetailerQueries)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(RetailerQueries)
    }

    @Test
    fun `produces returns the wired retailer for the session retailer`() {
        val dbRetailer = mockk<DbRetailer>()
        val layoutRetailer = mockk<LayoutRetailer>()
        stubSignedInSession()
        every { RetailerQueries.findByTokenOrNull(replica, retailerToken) } returns dbRetailer
        every { wireAdapter.toWire(dbRetailer) } returns layoutRetailer

        assertThat(producer.produces(sessionData)).isEqualTo(layoutRetailer)
        assertNoRetry()
    }

    @Test
    fun `produces recovers a retailer missing from the replica`() {
        val dbRetailer = mockk<DbRetailer>()
        val layoutRetailer = mockk<LayoutRetailer>()
        stubReplicaMiss()
        every { RetailerQueries.findByTokenOrNull(primary, retailerToken) } returns dbRetailer
        every { wireAdapter.toWire(dbRetailer) } returns layoutRetailer

        assertThat(producer.produces(sessionData)).isEqualTo(layoutRetailer)
        assertRetry(recovered = true)
    }

    @Test
    fun `a retailer recovered on primary can load cold international order history without another retailer read`() {
        val dbRetailer = mockk<DbRetailer>()
        stubReplicaMiss()
        every { RetailerQueries.findByTokenOrNull(primary, retailerToken) } returns dbRetailer
        every { wireAdapter.toWire(dbRetailer) } returns LayoutRetailer(token = retailerToken.id, countryCode = "FRA")
        val cache = LayoutRetailerHasInternationalOrdersCache(transactor, FakeEnv(), FakeCaffeineProvider)

        val retailer = LayoutRetailerToRetailerProducer().produces(producer.produces(sessionData))!!
        val country = InternationalShippingAndDutiesCountries.messagingCountry(retailer)!!
        mockkObject(BrandOrderQueries) {
            every {
                BrandOrderQueries.countInternationalBrandOrdersForRetailer(
                    session = replica,
                    retailerToken = retailerToken,
                    retailerDomesticCountries = CountryGroup.EUROPEAN_UNION.getMemberCountries(),
                )
            } returns 0L

            assertThat(cache.retailerHasManyInternationalOrders(retailer.token!!.toToken(), country)).isFalse()
        }
        verify(exactly = 1) { RetailerQueries.findByTokenOrNull(replica, retailerToken) }
        verify(exactly = 0) { RetailerQueries.findByToken(replica, retailerToken) }
        assertRetry(recovered = true)
    }

    @Test
    fun `produces throws not found when the retailer is missing from both reads`() {
        stubReplicaMiss()
        every { RetailerQueries.findByTokenOrNull(primary, retailerToken) } returns null

        assertThatThrownBy { producer.produces(sessionData) }
            .isNotFound("No Retailer found with token of $retailerToken")
        assertRetry(recovered = false)
    }

    @Test
    fun `produces returns null without reading the replica when the session has no retailer token`() {
        every { sessionData.retailerToken } returns null

        assertThat(producer.produces(sessionData)).isNull()
        verify(exactly = 0) { transactor.callReplicaReadOnly<Any?>(any()) }
        assertNoRetry()
    }

    private fun stubSignedInSession() {
        every { sessionData.retailerToken } returns retailerToken
        every { transactor.callReplicaReadOnly<Any?>(any()) } answers {
            val result = firstArg<(ReadSession) -> Any?>()(replica)
            replicaReadComplete = true
            result
        }
    }

    private fun stubReplicaMiss() {
        stubSignedInSession()
        every { RetailerQueries.findByTokenOrNull(replica, retailerToken) } returns null
        every { transactor.callPrimaryReadOnly<LayoutRetailer?>(block = any()) } answers {
            check(replicaReadComplete)
            secondArg<(ReadSession) -> LayoutRetailer?>()(primary)
        }
    }

    private fun assertRetry(recovered: Boolean) {
        assertThatMetric(RetailerPrimaryRetryMetric)
            .withLabels(Labels.ENDPOINT withValue Endpoint.PRODUCT_DETAIL_PAGE, Labels.RECOVERED withValue recovered)
            .hasCountOf(1)
    }

    private fun assertNoRetry() {
        verify(exactly = 0) { transactor.callPrimaryReadOnly<Any?>(any(), any()) }
        assertThatMetric(RetailerPrimaryRetryMetric)
            .withLabels(Labels.ENDPOINT.withAnyValue, Labels.RECOVERED.withAnyValue)
            .recordedNoMetrics()
    }
}
