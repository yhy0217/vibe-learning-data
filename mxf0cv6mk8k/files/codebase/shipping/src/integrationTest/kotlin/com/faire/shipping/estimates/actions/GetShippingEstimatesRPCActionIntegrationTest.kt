package com.faire.shipping.estimates.actions

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.ShippingCostEstimateAddress
import com.faire.shipping.proto.ShippingInferenceUnitItems
import com.faire.shipping.proto.ShippingProductOptionInfo
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class GetShippingEstimatesRPCActionIntegrationTest {
    @MiskTestModule
    private val module = TestShippingAppModule()

    @Inject
    private lateinit var action: GetShippingEstimatesRPCAction

    private val retailerToken = "r_123".toToken<RETAILER>()
    private val brandToken = "b_123".toToken<BRAND>()
    private val productToken = "p_123".toToken<PRODUCT>()
    private val productOptionToken = "po_123".toToken<PRODUCT_OPTION>()
    private val taxonomyTypeToken = "tt_123".toToken<TAXONOMY_TYPE>()
    private val shippingWindow = ShippingWindow(start = DateTime(2026, 5, 1, 0, 0), durationDays = 7)
    private val wholesalePrice = FaireMoney(amountCents = 1000L, currency = "USD")

    private val productOption = ShippingProductOptionInfo(
        brandToken = brandToken.id,
        productToken = productToken.id,
        productOptionToken = productOptionToken.id,
        wholesalePriceUsd = wholesalePrice,
        wholesalePriceRetailerCurrency = wholesalePrice,
        quantity = 2L,
        brandShipsFromCountry = ISO3166Alpha3.USA,
        taxonomyTypeToken = taxonomyTypeToken.id,
        isPreorderable = false,
        shippingWindow = shippingWindow.toProto(),
    )

    @Test
    fun `GetShippingEstimates returns a response for a cart request`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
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
                    items = listOf(productOption),
                ),
            ),
        )

        val response = action.GetShippingEstimates(request)

        // Cart flow should echo back the inference unit key in results.
        assertThat(response.results).hasSize(1)
        val result = response.results.single()
        assertThat(result.brandToken).isEqualTo(brandToken.id)
        assertThat(result.shippingWindow).isEqualTo(shippingWindow.toProto())
        assertThat(result.brandOrderToken).isNull()
    }

    @Test
    fun `GetShippingEstimates returns a response for a brand-order request`() {
        val brandOrderToken = "bo_123"
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    brandOrderToken = brandOrderToken,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(productOption),
                ),
            ),
        )

        val response = action.GetShippingEstimates(request)

        assertThat(response.results).hasSize(1)
        val result = response.results.single()
        assertThat(result.brandToken).isEqualTo(brandToken.id)
        assertThat(result.brandOrderToken).isEqualTo(brandOrderToken)
    }

    @Test
    fun `GetShippingEstimates handles multiple inference units in one request`() {
        val otherBrandToken = "b_456".toToken<BRAND>()
        val otherProductOption = productOption.copy(brandToken = otherBrandToken.id)
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(productOption),
                ),
                ShippingInferenceUnitItems(
                    brandToken = otherBrandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(otherProductOption),
                ),
            ),
        )

        val response = action.GetShippingEstimates(request)

        assertThat(response.results).hasSize(2)
        assertThat(response.results.mapNotNull { it.brandToken })
            .containsExactlyInAnyOrder(brandToken.id, otherBrandToken.id)
    }

    @Test
    fun `GetShippingEstimates handles a null shipping address`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            shippingAddress = null,
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(productOption),
                ),
            ),
        )

        val response = action.GetShippingEstimates(request)

        assertThat(response.results).hasSize(1)
        assertThat(response.results.single().brandToken).isEqualTo(brandToken.id)
    }

    @Test
    fun `GetShippingEstimates handles guaranteed shipping policy`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
            shippingAddress = ShippingCostEstimateAddress(
                country = ISO3166Alpha3.USA,
                city = "San Francisco",
                postalCode = "94103",
            ),
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(productOption),
                ),
            ),
        )

        val response = action.GetShippingEstimates(request)

        assertThat(response.results).hasSize(1)
        assertThat(response.results.single().brandToken).isEqualTo(brandToken.id)
    }
}
