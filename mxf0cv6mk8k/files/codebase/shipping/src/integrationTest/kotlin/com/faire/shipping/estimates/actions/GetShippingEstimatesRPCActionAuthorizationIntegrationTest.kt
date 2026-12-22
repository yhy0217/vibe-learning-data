package com.faire.shipping.estimates.actions

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.protos.ShippingWindow
import com.faire.misk.authentication.FaireAuthModule
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GrpcShippingRPCServiceApisClient
import com.faire.shipping.proto.ShippingCostEstimateAddress
import com.faire.shipping.proto.ShippingInferenceUnitItems
import com.faire.shipping.proto.ShippingProductOptionInfo
import com.squareup.wire.GrpcClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.jetty.JettyService
import okhttp3.OkHttpClient
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

/**
 * [GetShippingEstimatesRPCAction] declares an optional `@UserSession` so the caller's session is forwarded to the
 * inference feature store, which deprioritizes session-less ScyllaDB reads. Callers without a session (jobs and
 * backfills) must keep working, so exercise the endpoint over the wire to cover the authorization interceptors.
 */
@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetShippingEstimatesRPCActionAuthorizationIntegrationTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(TestShippingAppModule())
            install(FaireAuthModule())
        }
    }

    @Inject
    private lateinit var jettyService: JettyService

    private val brandToken = "b_123".toToken<BRAND>()
    private val shippingWindow = ShippingWindow(start = DateTime(2026, 5, 1, 0, 0), durationDays = 7)
    private val wholesalePrice = FaireMoney(amountCents = 1000L, currency = "USD")

    @Test
    fun `backend callers without a session are authorized`() {
        val client = GrpcShippingRPCServiceApisClient(
            GrpcClient.Builder()
                .client(OkHttpClient())
                .baseUrl(jettyService.httpServerUrl)
                .build(),
        )
        val request = GetShippingEstimatesRequest(
            retailerToken = "r_123".toToken<RETAILER>().id,
            retailerCurrency = "USD",
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            shippingAddress = ShippingCostEstimateAddress(
                country = ISO3166Alpha3.USA,
                city = "San Francisco",
                postalCode = "94103",
            ),
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(
                        ShippingProductOptionInfo(
                            brandToken = brandToken.id,
                            productToken = "p_123".toToken<PRODUCT>().id,
                            productOptionToken = "po_123".toToken<PRODUCT_OPTION>().id,
                            wholesalePriceUsd = wholesalePrice,
                            wholesalePriceRetailerCurrency = wholesalePrice,
                            quantity = 2L,
                            brandShipsFromCountry = ISO3166Alpha3.USA,
                            taxonomyTypeToken = "tt_123".toToken<TAXONOMY_TYPE>().id,
                            isPreorderable = false,
                            shippingWindow = shippingWindow.toProto(),
                        ),
                    ),
                ),
            ),
        )

        val response = client.GetShippingEstimates().executeBlocking(request)

        assertThat(response.results).hasSize(1)
        assertThat(response.results.single().brandToken).isEqualTo(brandToken.id)
    }
}
