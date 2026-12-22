package com.faire.layout.retailer_assistant

import com.faire.brands.BrandEvent
import com.faire.common.Token
import com.faire.common.TokenType.USER
import com.faire.core.inject.seedMapEntry
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.session.TestSessionDataProvider
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.LOADER
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Labels.REASON
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Loader
import com.faire.layout.retailer_assistant.RetailerAssistantLoaderUnavailableMetric.Reason
import com.faire.producers.internal.ApplyProducerTimeouts
import com.faire.proto.data.BasicUser
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsResponse
import com.faire.retailers.RetailerEvent
import com.faire.retailers.client.FakeRetailersServiceClient
import com.faire.retailers.insider.MembershipEligibility
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.Action
import misk.inject.ReusableTestModule
import misk.inject.keyOf
import misk.scope.ActionScope
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.FakeHttpCall
import misk.web.HttpCall
import okhttp3.Headers
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Optional
import javax.servlet.http.HttpServletRequest

@MiskTest(startService = true)
@TagProductArea(ProductArea.AI_TOOLS)
internal class RetailerAssistantProductsAndBrandsTimeoutTest {
    @MiskTestModule
    val module = TestModule()

    class TestModule : ReusableTestModule() {
        override fun configure() {
            install(
                Modules.override(TestLayoutAppModule()).with(
                    object : KAbstractModule() {
                        override fun configure() {
                            bind<ApplyProducerTimeouts>().toInstance(ApplyProducerTimeouts(true))
                        }
                    },
                ),
            )
        }
    }

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var sessionDataProvider: TestSessionDataProvider

    @Inject
    private lateinit var actionScope: ActionScope

    @Inject
    private lateinit var service: RetailerAssistantProductsAndBrandsService

    @Inject
    private lateinit var retailersServiceClient: FakeRetailersServiceClient

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Test
    fun `leaves shipping and benefits unset when the free-shipping offers lookup times out`() {
        val retailer = createInsiderRetailer()
        retailersServiceClient.holdDetailedFreeShippingReasonsLookups()
        val brand = testSetupHelper.createBrand()

        val response = try {
            fetch(retailer, brand)
        } finally {
            retailersServiceClient.releaseDetailedFreeShippingReasonsLookups()
        }

        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(name).isEqualTo(brand.name)
            assertThat(insiderBenefits).isNotNull()
            assertThat(shippingAndBenefits).isNull()
        }
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.INSIDER_FREE_SHIPPING_REASONS, REASON withValue Reason.TIMEOUT)
            .hasCountOf(1)
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withAnyLabels()
            .withLabels(LOADER withValue Loader.FREE_SHIPPING_OFFERS)
            .recordedNoMetrics()
    }

    @Test
    fun `reads the Insider free-shipping reasons while the Insider benefits lookup is still running`() {
        val retailer = createInsiderRetailer()
        retailersServiceClient.holdInsiderBenefitsLookups()
        val brand = testSetupHelper.createBrand()

        val response = try {
            fetch(retailer, brand)
        } finally {
            retailersServiceClient.releaseInsiderBenefitsLookups()
        }

        with(response.brandsByToken.getValue(brand.token.id)) {
            assertThat(name).isEqualTo(brand.name)
            assertThat(insiderBenefits).isNull()
            assertThat(shippingAndBenefits).isNull()
        }
        assertThat(retailersServiceClient.detailedFreeShippingReasonsLookupCount).isEqualTo(1)
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withLabels(LOADER withValue Loader.INSIDER_BENEFITS, REASON withValue Reason.TIMEOUT)
            .hasCountOf(1)
        assertThatMetric(RetailerAssistantLoaderUnavailableMetric)
            .withAnyLabels()
            .withLabels(LOADER withValue Loader.FREE_SHIPPING_OFFERS)
            .recordedNoMetrics()
    }

    private fun createInsiderRetailer(): RetailerEvent {
        val retailer = testSetupHelper.createRetailer()
        membershipTestUtils.enrollInInsiderWithCompleteLatestMembership(
            retailer.token,
            MembershipEligibility.NAM_V3_1999,
        )
        return retailer
    }

    private fun fetch(retailer: RetailerEvent, brand: BrandEvent): BatchFetchRetailerAssistantProductsAndBrandsResponse {
        val sessionData = sessionDataProvider.set(
            user = BasicUser(token = Token.generate<USER>().id),
            retailerToken = retailer.token,
        )
        return actionScope.create(
            mapOf(
                keyOf<HttpCall>() to FakeHttpCall(requestHeaders = Headers.Builder().build()),
                seedMapEntry(Optional.empty<Action>()),
                seedMapEntry(Optional.of(sessionData)),
                seedMapEntry(Optional.empty<HttpServletRequest>()),
            ),
        ).inScope {
            service.batchFetch(
                request = BatchFetchRetailerAssistantProductsAndBrandsRequest(brandTokens = listOf(brand.token.id)),
                retailerToken = retailer.token,
            )
        }
    }
}
