package com.faire.layout.product_page

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.observability.metrics.test.withAnyValue
import com.faire.layout.persistence.RetailerPurchasedProductQueries
import com.faire.layout.persistence.RetailerPurchasedProductQueries.BrandJourneyRow
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@TagProductArea(ProductArea.PRODUCT_PAGE)
@ExtendWith(TestMetricsExtension::class)
internal class BuyModeJourneyResolverTest {
    private val transactor = mockk<Transactor>()
    private val session = mockk<ReadSession>()
    private val retailer = Token.generate<RETAILER>()
    private val brand = Token.generate<BRAND>()
    private lateinit var resolver: BuyModeJourneyResolver

    @BeforeEach
    fun setup() {
        Logger.addExternalLoggerFactory(TestWarningAppender.getFactory())
        TestWarningAppender.removeMessagesContaining("Buy Mode brand journey lookup failed")
        resolver = BuyModeJourneyResolver(transactor)
        mockkObject(RetailerPurchasedProductQueries)
        every { transactor.callReplicaReadOnly<Any>(any()) } answers { firstArg<(ReadSession) -> Any>()(session) }
    }

    @AfterEach
    fun cleanup() {
        unmockkObject(RetailerPurchasedProductQueries)
    }

    @Test
    fun `ordered purchase returns its anchor`() {
        val anchor = 1001L.toDateTime()
        every { RetailerPurchasedProductQueries.findBrandJourneyRowByRetailerAndBrand(session, retailer, brand) } returns
            BrandJourneyRow(hasOrdered = true, anchor = anchor)

        assertThat(resolver.resolve(retailer, brand)).isEqualTo(BuyModeJourney.Returning(anchor))
        MetricAssert.assertThatMetric(BuyModeJourneyUnknownMetric)
            .withLabels(BuyModeJourneyUnknownMetric.Labels.REASON.withAnyValue)
            .recordedNoMetrics()
    }

    @Test
    fun `no ordered purchases is new to brand`() {
        every { RetailerPurchasedProductQueries.findBrandJourneyRowByRetailerAndBrand(session, retailer, brand) } returns
            BrandJourneyRow(hasOrdered = false, anchor = null)

        assertThat(resolver.resolve(retailer, brand)).isEqualTo(BuyModeJourney.NewToBrand)
    }

    @Test
    fun `lookup failures preserve throttled diagnostics and count each unknown`() {
        val failure = IllegalStateException("unavailable")
        every { transactor.callReplicaReadOnly<Any>(any()) } throws failure

        assertThat(resolver.resolve(retailer, brand))
            .isEqualTo(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED))
        assertThat(resolver.resolve(retailer, brand))
            .isEqualTo(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.LOOKUP_FAILED))
        MetricAssert.assertThatMetric(BuyModeJourneyUnknownMetric)
            .withLabels(BuyModeJourneyUnknownMetric.Labels.REASON withValue BuyModeJourneyUnknownReason.LOOKUP_FAILED)
            .hasCountOf(2)
        val diagnostics = TestWarningAppender.takeLastEntriesContaining {
            it.message == "Buy Mode brand journey lookup failed"
        }
        assertThat(diagnostics).hasSize(1)
        with(diagnostics.single()) {
            assertThat(throwable).isSameAs(failure)
            assertThat(metadata[CustomLogDetails.key("retailerToken")]).isEqualTo(retailer.id)
            assertThat(metadata[CustomLogDetails.key("brandToken")]).isEqualTo(brand.id)
        }
    }

    @Test
    fun `ordered purchase without an anchor is unknown`() {
        every { RetailerPurchasedProductQueries.findBrandJourneyRowByRetailerAndBrand(session, retailer, brand) } returns
            BrandJourneyRow(hasOrdered = true, anchor = null)

        assertThat(resolver.resolve(retailer, brand))
            .isEqualTo(BuyModeJourney.Unknown(BuyModeJourneyUnknownReason.MISSING_ANCHOR))
    }
}
