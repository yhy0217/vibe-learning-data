package com.faire.trends

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.TREND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.ImpressionTester
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.trends.producers.TrendsLeanProductTilesProducer
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.TRENDS)
@MiskTest(startService = true)
internal class TrendsLeanProductTilesProducerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var trendsLeanProductTilesProducer: TrendsLeanProductTilesProducer

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent
    private lateinit var product2: ProductEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()

        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brand.token)
        product2 = testSetupHelper.createProductForBrand(brand.token)
    }

    @Test
    fun `impressions are sent from backend for trend details page`() {
        val productTokens = listOf(
            product.token,
            product2.token,
        )

        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = Token.generate<TREND>(),
        )

        retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                productTokens,
                "request-123",
            )
        }

        assertThat(impressionTester.getImpressionRequests()).hasSize(1)
        assertThat(impressionTester.getProductImpressions()).hasSize(2)
    }

    @Test
    fun `impression request is recorded for trend details page`() {
        val trendToken = Token.generate<TREND>()
        val productTokens = listOf(
            product.token,
            product2.token,
        )

        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = trendToken,
        )

        retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                productTokens,
                "request-123",
            )
        }

        val impressionRequest = impressionTester.getImpressionRequests().single()

        with(impressionRequest) {
            assertThat(retailerToken).isEqualTo(retailerUser.token.toString())
            assertThat(path).isEqualTo("/trends/${trendToken.id}")
            assertThat(requestId).isEqualTo("request-123")
        }

        with(impressionTester.getProductImpressions()) {
            assertThat(this).hasSize(2)
            assertThat(this.map { it.retailerToken }).containsOnly(retailerUser.token.toString())
            assertThat(this.map { it.productToken }).containsExactly(
                product.token.toString(),
                product2.token.toString(),
            )
            assertThat(this.map { it.path }).containsOnly("/trends/${trendToken.id}")
            assertThat(this.map { it.requestId }).containsOnly("request-123")
            assertThat(this.map { it.impressionId }).doesNotHaveDuplicates()
            assertThat(this.map { it.requestId }).containsOnly(impressionRequest.requestId)
            assertThat(this.map { it.containerName }).allMatch { it == null }
            assertThat(this.map { it.visitId }.distinct()).hasSize(1)
        }
    }

    @Test
    fun `empty product tokens returns empty results`() {
        val inputRequest = TrendsComponentsInput(
            retailerToken = retailerUser.token,
            trendToken = Token.generate<TREND>(),
        )

        val result = retailerUser.inSession {
            trendsLeanProductTilesProducer.produces(
                inputRequest,
                listOf(),
                "request-123",
            )
        }

        with(result) {
            assertThat(products).isEmpty()
            assertThat(brands).isEmpty()
        }

        assertThat(impressionTester.getImpressionRequests()).isEmpty()
        assertThat(impressionTester.getProductImpressions()).isEmpty()
    }
}
