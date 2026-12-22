package com.faire.shipments.estimates

import com.faire.address.Country
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.ShippingWindow
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingCostResult
import com.faire.proto.data.ShippingEstimatePolicy
import com.faire.proto.data.StateOrProvince
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost.BrandOrderUnit
import com.faire.shipments.cost.BrandShippingWindow
import com.faire.shipments.cost_prediction.BrandContactInfo
import com.faire.shipments.cost_prediction.BrandOrderKey
import com.faire.shipments.cost_prediction.BrandShippingInfo
import com.faire.shipments.cost_prediction.RetailerContactInfo
import com.faire.shipments.cost_prediction.ShippingCostEstimateRequest
import com.faire.shipments.cost_prediction.ShippingCostEstimator
import com.faire.shipments.cost_prediction.ShippingCostEstimatorResponse
import com.faire.shipments.cost_prediction.toShippingCostEstimatorRequest
import com.faire.shipments.data.toShippingCostAddress
import com.faire.shipping.proto.GetShippingEstimatesRequest
import com.faire.shipping.proto.GetShippingEstimatesRequestResponse
import com.faire.shipping.proto.ShippingCostEstimateAddress
import com.faire.shipping.proto.ShippingInferenceUnitItems
import com.faire.shipping.proto.ShippingInferenceUnitResult
import com.faire.shipping.proto.ShippingProductOptionInfo
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.Test
import com.faire.shipping.proto.BrandShippingInfo as BrandShippingInfoProto

@TagProductArea(ProductArea.SHIPPING)
internal class GetShippingEstimatesConversionsTest {

    private val retailerToken = "r_123".toToken<RETAILER>()
    private val brandToken = "b_123".toToken<BRAND>()
    private val brandOrderToken = "bo_123".toToken<BRAND_ORDER>()
    private val cartToken = "c_123".toToken<CART>()
    private val productToken = "p_123".toToken<PRODUCT>()
    private val productOptionToken = "po_123".toToken<PRODUCT_OPTION>()
    private val taxonomyTypeToken = "tt_123".toToken<TAXONOMY_TYPE>()
    private val shippingWindow = ShippingWindow(start = DateTime(2026, 5, 1, 0, 0), durationDays = 7)
    private val wholesalePrice = FaireMoney(amountCents = 1000L, currency = "USD")
    private val shippingAddressProto = ShippingCostEstimateAddress(
        country = ISO3166Alpha3.USA,
        city = "San Francisco",
        postalCode = "94103",
    )
    private val originAddressProto = Address(
        iso3CountryCode = ISO3166Alpha3.USA,
        address1 = "742 Evergreen Terrace",
        city = "New York",
        postalCode = "10001",
    )

    private val protoProductOption = ShippingProductOptionInfo(
        brandToken = brandToken.id,
        productToken = productToken.id,
        productOptionToken = productOptionToken.id,
        wholesalePriceUsd = wholesalePrice,
        wholesalePriceRetailerCurrency = wholesalePrice,
        quantity = 2L,
        brandShipsFromCountry = ISO3166Alpha3.USA,
        taxonomyTypeToken = taxonomyTypeToken.id,
        isPreorderable = true,
        shippingWindow = shippingWindow.toProto(),
    )

    private val domainProductOption = ShippingCostEstimator.ProductOptionShippingInfo(
        brandToken = brandToken,
        productToken = productToken,
        productOptionToken = productOptionToken,
        productOptionWholesalePrice = wholesalePrice,
        productOptionWholesalePriceRetailerCurrency = wholesalePrice,
        productOptionQuantity = 2L,
        productOptionBrandShipsFromCountry = Country.USA,
        taxonomyTypeToken = taxonomyTypeToken,
        isProductPreorderable = true,
        shippingWindow = shippingWindow,
    )

    // --- GetShippingEstimatesRequest.toShippingCostEstimatorRequest ---

    @Test
    fun `toShippingCostEstimatorRequest maps all top-level fields`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            parentKey = cartToken.id,
            shippingAddress = shippingAddressProto,
            isUpfunnel = true,
            shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(brandToken = brandToken.id, items = listOf(protoProductOption)),
            ),
            brandShippingInfos = listOf(
                BrandShippingInfoProto(
                    brandToken = brandToken.id,
                    originAddress = originAddressProto,
                    brandCurrency = "EUR",
                    isInternal = true,
                ),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        assertThat(result.retailerToken).isEqualTo(retailerToken)
        assertThat(result.retailerCurrency).isEqualTo(CurrencyUnit.USD)
        assertThat(result.parentKey).isEqualTo(cartToken.id)
        assertThat(result.shippingAddress?.country).isEqualTo(Country.USA)
        assertThat(result.isUpfunnel).isTrue()
        assertThat(result.shippingEstimatePolicy).isEqualTo(ShippingEstimatePolicy.GUARANTEED_FULL)
        val brandInfo = result.brandShippingInfoByBrandToken[brandToken]
        assertThat(brandInfo).isNotNull()
        assertThat(brandInfo!!.originAddress?.iso3CountryCode).isEqualTo(ISO3166Alpha3.USA)
        assertThat(brandInfo.originAddress?.address1).isEqualTo("742 Evergreen Terrace")
        assertThat(brandInfo.originAddress?.city).isEqualTo("New York")
        assertThat(brandInfo.brandCurrency).isEqualTo(CurrencyUnit.EUR)
        assertThat(brandInfo.isInternal).isTrue()
    }

    @Test
    fun `toShippingCostEstimatorRequest defaults missing optional fields`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(brandToken = brandToken.id, items = listOf(protoProductOption)),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        assertThat(result.shippingEstimatePolicy).isEqualTo(ShippingEstimatePolicy.ESTIMATE_ONLY)
        assertThat(result.isUpfunnel).isFalse()
        assertThat(result.brandShippingInfoByBrandToken).isEmpty()
        assertThat(result.shippingAddress).isNull()
        assertThat(result.parentKey).isNull()
    }

    @Test
    fun `toShippingCostEstimatorRequest maps inference unit to BrandShippingWindow when no brandOrderToken`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(protoProductOption),
                ),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        val key = result.productOptionsInfoByInferenceUnit.keys.single()
        assertThat(key).isInstanceOf(BrandShippingWindow::class.java)
        val brandShippingWindow = key as BrandShippingWindow
        assertThat(brandShippingWindow.brandToken).isEqualTo(brandToken)
        assertThat(brandShippingWindow.brandAndShippingWindow.shippingWindow?.start?.millis)
            .isEqualTo(shippingWindow.start.millis)
    }

    @Test
    fun `toShippingCostEstimatorRequest maps inference unit to BrandOrderUnit when brandOrderToken present`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    brandOrderToken = brandOrderToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(protoProductOption),
                ),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        val key = result.productOptionsInfoByInferenceUnit.keys.single()
        assertThat(key).isInstanceOf(BrandOrderUnit::class.java)
        val brandOrderUnit = key as BrandOrderUnit
        assertThat(brandOrderUnit.brandToken).isEqualTo(brandToken)
        assertThat(brandOrderUnit.brandOrderToken).isEqualTo(brandOrderToken)
    }

    @Test
    fun `toShippingCostEstimatorRequest marks BrandShippingWindow unit as isFaireSource when proto flag is set`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(protoProductOption),
                    isFaireSource = true,
                ),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        val unit = result.productOptionsInfoByInferenceUnit.keys.single()
        assertThat(result.isFaireSourceInferenceUnits).containsExactly(unit)
    }

    @Test
    fun `toShippingCostEstimatorRequest marks BrandOrderUnit as isFaireSource when proto flag is set`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    brandOrderToken = brandOrderToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(protoProductOption),
                    isFaireSource = true,
                ),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        val unit = result.productOptionsInfoByInferenceUnit.keys.single()
        assertThat(result.isFaireSourceInferenceUnits).containsExactly(unit)
    }

    @Test
    fun `toShippingCostEstimatorRequest isFaireSourceInferenceUnits is empty when no unit has isFaireSource set`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    items = listOf(protoProductOption),
                ),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        assertThat(result.isFaireSourceInferenceUnits).isEmpty()
    }

    @Test
    fun `toShippingCostEstimatorRequest maps product option fields`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(brandToken = brandToken.id, items = listOf(protoProductOption)),
            ),
        )

        val result = request.toShippingCostEstimatorRequest()

        val productOption = result.productOptionsInfoByInferenceUnit.values.single().single()
        assertThat(productOption.brandToken).isEqualTo(brandToken)
        assertThat(productOption.productToken).isEqualTo(productToken)
        assertThat(productOption.productOptionToken).isEqualTo(productOptionToken)
        assertThat(productOption.productOptionWholesalePrice).isEqualTo(wholesalePrice)
        assertThat(productOption.productOptionQuantity).isEqualTo(2L)
        assertThat(productOption.productOptionBrandShipsFromCountry).isEqualTo(Country.USA)
        assertThat(productOption.taxonomyTypeToken).isEqualTo(taxonomyTypeToken)
        assertThat(productOption.isProductPreorderable).isTrue()
        assertThat(productOption.shippingWindow?.start?.millis).isEqualTo(shippingWindow.start.millis)
    }

    // --- ShippingCostEstimatorResponse.toGetShippingEstimatesRequestResponse ---

    @Test
    fun `toGetShippingEstimatesRequestResponse maps BrandShippingWindow result`() {
        val costResult = ShippingCostResult()
        val response = ShippingCostEstimatorResponse(
            inferenceUnitToCostResult = mapOf(
                BrandShippingWindow(BrandAndShippingWindow(brandToken, shippingWindow)) to costResult,
            ),
            shippingInferenceToken = "inf_token",
        )

        val result = response.toGetShippingEstimatesRequestResponse()

        assertThat(result.shippingInferenceToken).isEqualTo("inf_token")
        val unitResult = result.results.single()
        assertThat(unitResult.brandToken).isEqualTo(brandToken.id)
        assertThat(unitResult.shippingWindow).isEqualTo(shippingWindow.toProto())
        assertThat(unitResult.brandOrderToken).isNull()
        assertThat(unitResult.costResult).isEqualTo(costResult)
    }

    @Test
    fun `toGetShippingEstimatesRequestResponse maps BrandOrderUnit result`() {
        val costResult = ShippingCostResult()
        val response = ShippingCostEstimatorResponse(
            inferenceUnitToCostResult = mapOf(
                BrandOrderUnit(brandOrderToken, brandToken, shippingWindow) to costResult,
            ),
        )

        val result = response.toGetShippingEstimatesRequestResponse()

        val unitResult = result.results.single()
        assertThat(unitResult.brandToken).isEqualTo(brandToken.id)
        assertThat(unitResult.brandOrderToken).isEqualTo(brandOrderToken.id)
        assertThat(unitResult.shippingWindow).isEqualTo(shippingWindow.toProto())
        assertThat(unitResult.costResult).isEqualTo(costResult)
    }

    // --- ShippingCostEstimateRequest.toGetShippingEstimatesRequest ---

    @Test
    fun `toGetShippingEstimatesRequest maps all top-level fields`() {
        val request = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = shippingAddressProto,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, shippingWindow) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
            isUpfunnel = true,
            brandShippingInfoByBrandToken = mapOf(
                brandToken to BrandShippingInfo(
                    originAddress = originAddressProto,
                    brandCurrency = CurrencyUnit.EUR,
                    isInternal = true,
                ),
            ),
        )

        val result = request.toGetShippingEstimatesRequest()

        assertThat(result.retailerToken).isEqualTo(retailerToken.id)
        assertThat(result.retailerCurrency).isEqualTo("USD")
        assertThat(result.parentKey).isEqualTo(cartToken.id)
        assertThat(result.shippingAddress).isEqualTo(shippingAddressProto)
        assertThat(result.isUpfunnel).isTrue()
        assertThat(result.shippingEstimatePolicy).isEqualTo(ShippingEstimatePolicy.GUARANTEED_FULL)
        val brandInfoProto = result.brandShippingInfos.single()
        assertThat(brandInfoProto.brandToken).isEqualTo(brandToken.id)
        assertThat(brandInfoProto.originAddress).isEqualTo(originAddressProto)
        assertThat(brandInfoProto.brandCurrency).isEqualTo("EUR")
        assertThat(brandInfoProto.isInternal).isTrue()
    }

    @Test
    fun `toGetShippingEstimatesRequest omits null optional fields`() {
        val request = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = null,
            shippingAddress = null,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, null) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
        )

        val result = request.toGetShippingEstimatesRequest()

        assertThat(result.parentKey).isNull()
        assertThat(result.shippingAddress).isNull()
        assertThat(result.brandShippingInfos).isEmpty()
    }

    @Test
    fun `toGetShippingEstimatesRequest builds brand-shipping-window inference units for cart flow`() {
        val request = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = null,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, shippingWindow) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
        )

        val result = request.toGetShippingEstimatesRequest()

        val unit = result.inferenceUnits.single()
        assertThat(unit.brandToken).isEqualTo(brandToken.id)
        assertThat(unit.shippingWindow).isEqualTo(shippingWindow.toProto())
        assertThat(unit.brandOrderToken).isNull()
        assertThat(unit.items).hasSize(1)
    }

    @Test
    fun `toGetShippingEstimatesRequest builds brand-order inference units when productOptionsInfoByBrandOrder is set`() {
        val request = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = null,
            shippingAddress = null,
            productOptionsInfoByBrandShippingWindow = mapOf(),
            productOptionsInfoByBrandOrder = mapOf(
                BrandOrderKey(brandOrderToken, brandToken, shippingWindow) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
        )

        val result = request.toGetShippingEstimatesRequest()

        val unit = result.inferenceUnits.single()
        assertThat(unit.brandToken).isEqualTo(brandToken.id)
        assertThat(unit.brandOrderToken).isEqualTo(brandOrderToken.id)
        assertThat(unit.shippingWindow).isEqualTo(shippingWindow.toProto())
        assertThat(unit.items).hasSize(1)
    }

    @Test
    fun `toGetShippingEstimatesRequest maps product option fields`() {
        val request = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = null,
            shippingAddress = null,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, null) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
        )

        val result = request.toGetShippingEstimatesRequest()

        val item = result.inferenceUnits.single().items.single()
        assertThat(item.brandToken).isEqualTo(brandToken.id)
        assertThat(item.productToken).isEqualTo(productToken.id)
        assertThat(item.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(item.wholesalePriceUsd).isEqualTo(wholesalePrice)
        assertThat(item.quantity).isEqualTo(2L)
        assertThat(item.brandShipsFromCountry).isEqualTo(ISO3166Alpha3.USA)
        assertThat(item.taxonomyTypeToken).isEqualTo(taxonomyTypeToken.id)
        assertThat(item.isPreorderable).isTrue()
        assertThat(item.shippingWindow).isEqualTo(shippingWindow.toProto())
    }

    // --- GetShippingEstimatesRequestResponse.toShippingCostEstimateResponse ---

    @Test
    fun `toShippingCostEstimateResponse maps brand-shipping-window results`() {
        val costResult = ShippingCostResult()
        val response = GetShippingEstimatesRequestResponse(
            results = listOf(
                ShippingInferenceUnitResult(
                    brandToken = brandToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    costResult = costResult,
                ),
            ),
            shippingInferenceToken = "inf_token",
        )

        val result = response.toShippingCostEstimateResponse()

        assertThat(result.shippingInferenceToken).isEqualTo("inf_token")
        val entry = result.brandShippingWindowToCostResult.entries.single()
        assertThat(entry.key.brandToken).isEqualTo(brandToken)
        assertThat(entry.key.shippingWindow?.start?.millis).isEqualTo(shippingWindow.start.millis)
        assertThat(entry.value).isEqualTo(costResult)
        assertThat(result.brandOrderToCostResult).isNull()
    }

    @Test
    fun `toShippingCostEstimateResponse maps brand-order results`() {
        val costResult = ShippingCostResult()
        val response = GetShippingEstimatesRequestResponse(
            results = listOf(
                ShippingInferenceUnitResult(
                    brandToken = brandToken.id,
                    brandOrderToken = brandOrderToken.id,
                    shippingWindow = shippingWindow.toProto(),
                    costResult = costResult,
                ),
            ),
        )

        val result = response.toShippingCostEstimateResponse()

        assertThat(result.brandShippingWindowToCostResult).isEmpty()
        val entry = result.brandOrderToCostResult!!.entries.single()
        assertThat(entry.key).isEqualTo(brandOrderToken)
        assertThat(entry.value).isEqualTo(costResult)
    }

    @Test
    fun `toShippingCostEstimateResponse routes mixed results to the correct maps`() {
        val cartCost = ShippingCostResult()
        val orderCost = ShippingCostResult()
        val response = GetShippingEstimatesRequestResponse(
            results = listOf(
                ShippingInferenceUnitResult(brandToken = brandToken.id, costResult = cartCost),
                ShippingInferenceUnitResult(
                    brandToken = brandToken.id,
                    brandOrderToken = brandOrderToken.id,
                    costResult = orderCost,
                ),
            ),
        )

        val result = response.toShippingCostEstimateResponse()

        assertThat(result.brandShippingWindowToCostResult).hasSize(1)
        assertThat(result.brandShippingWindowToCostResult.values.single()).isEqualTo(cartCost)
        assertThat(result.brandOrderToCostResult).hasSize(1)
        assertThat(result.brandOrderToCostResult!![brandOrderToken]).isEqualTo(orderCost)
    }

    @Test
    fun `toShippingCostEstimateResponse returns null brandOrderToCostResult when no brand-order results`() {
        val response = GetShippingEstimatesRequestResponse(
            results = listOf(
                ShippingInferenceUnitResult(brandToken = brandToken.id, costResult = ShippingCostResult()),
            ),
        )

        val result = response.toShippingCostEstimateResponse()

        assertThat(result.brandOrderToCostResult).isNull()
    }

    // --- Round-trip tests ---

    @Test
    fun `ShippingCostEstimateRequest round-trips through proto conversion`() {
        val original = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = shippingAddressProto,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, shippingWindow) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.GUARANTEED_FULL,
            isUpfunnel = true,
            brandShippingInfoByBrandToken = mapOf(
                brandToken to BrandShippingInfo(
                    originAddress = originAddressProto,
                    brandCurrency = CurrencyUnit.EUR,
                    isInternal = true,
                ),
            ),
        )

        val roundTripped = original.toGetShippingEstimatesRequest().toShippingCostEstimatorRequest()

        assertThat(roundTripped.retailerToken).isEqualTo(retailerToken)
        assertThat(roundTripped.retailerCurrency).isEqualTo(CurrencyUnit.USD)
        assertThat(roundTripped.parentKey).isEqualTo(cartToken.id)
        assertThat(roundTripped.shippingAddress).isEqualTo(shippingAddressProto.toShippingCostAddress())
        assertThat(roundTripped.isUpfunnel).isTrue()
        assertThat(roundTripped.shippingEstimatePolicy).isEqualTo(ShippingEstimatePolicy.GUARANTEED_FULL)
        val brandInfo = roundTripped.brandShippingInfoByBrandToken[brandToken]
        assertThat(brandInfo).isNotNull()
        assertThat(brandInfo!!.originAddress).isEqualTo(originAddressProto)
        assertThat(brandInfo.brandCurrency).isEqualTo(CurrencyUnit.EUR)
        assertThat(brandInfo.isInternal).isTrue()
        val key = roundTripped.productOptionsInfoByInferenceUnit.keys.single() as BrandShippingWindow
        assertThat(key.brandToken).isEqualTo(brandToken)
        val item = roundTripped.productOptionsInfoByInferenceUnit.values.single().single()
        assertThat(item.brandToken).isEqualTo(domainProductOption.brandToken)
        assertThat(item.productOptionToken).isEqualTo(domainProductOption.productOptionToken)
        assertThat(item.productOptionQuantity).isEqualTo(domainProductOption.productOptionQuantity)
        assertThat(item.productOptionBrandShipsFromCountry).isEqualTo(Country.USA)
    }

    @Test
    fun `ShippingCostEstimateRequest round-trips multi-brand brandShippingInfo map`() {
        val brandToken2 = "b_456".toToken<BRAND>()
        val originAddressProto2 = Address(
            iso3CountryCode = ISO3166Alpha3.CAN,
            city = "Toronto",
            postalCode = "M5V",
        )
        val original = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = shippingAddressProto,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, shippingWindow) to listOf(domainProductOption),
                BrandAndShippingWindow(brandToken2, shippingWindow) to listOf(domainProductOption.copy(brandToken = brandToken2)),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            brandShippingInfoByBrandToken = mapOf(
                brandToken to BrandShippingInfo(
                    originAddress = originAddressProto,
                    brandCurrency = CurrencyUnit.USD,
                    isInternal = false,
                ),
                brandToken2 to BrandShippingInfo(
                    originAddress = originAddressProto2,
                    brandCurrency = CurrencyUnit.CAD,
                    isInternal = true,
                ),
            ),
        )

        val roundTripped = original.toGetShippingEstimatesRequest().toShippingCostEstimatorRequest()

        assertThat(roundTripped.brandShippingInfoByBrandToken).hasSize(2)
        val info1 = roundTripped.brandShippingInfoByBrandToken.getValue(brandToken)
        assertThat(info1.originAddress?.city).isEqualTo("New York")
        assertThat(info1.brandCurrency).isEqualTo(CurrencyUnit.USD)
        assertThat(info1.isInternal).isFalse()
        val info2 = roundTripped.brandShippingInfoByBrandToken.getValue(brandToken2)
        assertThat(info2.originAddress?.city).isEqualTo("Toronto")
        assertThat(info2.brandCurrency).isEqualTo(CurrencyUnit.CAD)
        assertThat(info2.isInternal).isTrue()
    }

    @Test
    fun `ShippingCostEstimateRequest round-trips destinationAddress`() {
        val destinationAddress = Address(
            token = "a_dest1",
            iso3CountryCode = ISO3166Alpha3.USA,
            address1 = "123 Main St",
            address2 = "Apt 4",
            city = "San Francisco",
            stateOrProvince = StateOrProvince.USA_CA,
            postalCode = "94103",
            name = "Recipient Name",
        )
        val original = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = shippingAddressProto,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, null) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            destinationAddress = destinationAddress,
        )

        val roundTripped = original.toGetShippingEstimatesRequest().toShippingCostEstimatorRequest()

        assertThat(roundTripped.destinationAddress).isEqualTo(destinationAddress)
        assertThat(roundTripped.destinationAddress?.address1).isEqualTo("123 Main St")
        assertThat(roundTripped.destinationAddress?.address2).isEqualTo("Apt 4")
        assertThat(roundTripped.destinationAddress?.name).isEqualTo("Recipient Name")
    }

    @Test
    fun `ShippingCostEstimateRequest round-trips useFbfStackedModel`() {
        val original = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = null,
            shippingAddress = null,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, null) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            useFbfStackedModel = true,
        )

        assertThat(original.toGetShippingEstimatesRequest().toShippingCostEstimatorRequest().useFbfStackedModel)
            .isTrue()
        assertThat(original.toShippingCostEstimatorRequest().useFbfStackedModel).isTrue()
    }

    @Test
    fun `toShippingCostEstimatorRequest does not ask for the FBF stacked model when the request leaves it unset`() {
        val request = GetShippingEstimatesRequest(
            retailerToken = retailerToken.id,
            retailerCurrency = "USD",
            inferenceUnits = listOf(
                ShippingInferenceUnitItems(brandToken = brandToken.id, items = listOf(protoProductOption)),
            ),
        )

        assertThat(request.toShippingCostEstimatorRequest().useFbfStackedModel).isFalse()
    }

    @Test
    fun `ShippingCostEstimateRequest round-trips empty brandShippingInfo map`() {
        val original = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = null,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, null) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
        )

        val roundTripped = original.toGetShippingEstimatesRequest().toShippingCostEstimatorRequest()

        assertThat(roundTripped.brandShippingInfoByBrandToken).isEmpty()
    }

    @Test
    fun `ShippingCostEstimateRequest round-trips brand and retailer contact info`() {
        val original = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = shippingAddressProto,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, null) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.EASYPOST_ESTIMATES_ONLY,
            brandShippingInfoByBrandToken = mapOf(
                brandToken to BrandShippingInfo(
                    originAddress = originAddressProto,
                    brandCurrency = CurrencyUnit.USD,
                    isInternal = false,
                    brandContactInfo = BrandContactInfo(
                        company = "Acme Brand",
                        email = "brand@example.com",
                        phoneNumber = "+1 415 555 0100",
                        ownerName = "Brand Owner",
                        vat = "GB123456789",
                        eori = "GB123456789000",
                        gst = "AU123456789",
                    ),
                ),
            ),
            retailerContactInfo = RetailerContactInfo(
                company = "Acme Retailer",
                email = "retailer@example.com",
                phoneNumber = "+1 415 555 0200",
                vat = "FR123456789",
                eori = "FR123456789000",
                gst = null,
            ),
        )

        val roundTripped = original.toGetShippingEstimatesRequest().toShippingCostEstimatorRequest()

        val brandContact = roundTripped.brandShippingInfoByBrandToken.getValue(brandToken).brandContactInfo
        assertThat(brandContact).isNotNull()
        assertThat(brandContact!!.company).isEqualTo("Acme Brand")
        assertThat(brandContact.email).isEqualTo("brand@example.com")
        assertThat(brandContact.phoneNumber).isEqualTo("+1 415 555 0100")
        assertThat(brandContact.ownerName).isEqualTo("Brand Owner")
        assertThat(brandContact.vat).isEqualTo("GB123456789")
        assertThat(brandContact.eori).isEqualTo("GB123456789000")
        assertThat(brandContact.gst).isEqualTo("AU123456789")

        val retailerContact = roundTripped.retailerContactInfo
        assertThat(retailerContact).isNotNull()
        assertThat(retailerContact!!.company).isEqualTo("Acme Retailer")
        assertThat(retailerContact.email).isEqualTo("retailer@example.com")
        assertThat(retailerContact.phoneNumber).isEqualTo("+1 415 555 0200")
        assertThat(retailerContact.vat).isEqualTo("FR123456789")
        assertThat(retailerContact.eori).isEqualTo("FR123456789000")
        assertThat(retailerContact.gst).isNull()
    }

    @Test
    fun `ShippingCostEstimateRequest round-trips null contact info`() {
        val original = ShippingCostEstimateRequest(
            retailerToken = retailerToken,
            retailerCurrency = CurrencyUnit.USD,
            cartToken = cartToken,
            shippingAddress = null,
            productOptionsInfoByBrandShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, null) to listOf(domainProductOption),
            ),
            shippingEstimatePolicy = ShippingEstimatePolicy.ESTIMATE_ONLY,
            brandShippingInfoByBrandToken = mapOf(
                brandToken to BrandShippingInfo(
                    originAddress = originAddressProto,
                    brandCurrency = CurrencyUnit.USD,
                    isInternal = false,
                ),
            ),
        )

        val roundTripped = original.toGetShippingEstimatesRequest().toShippingCostEstimatorRequest()

        assertThat(roundTripped.brandShippingInfoByBrandToken.getValue(brandToken).brandContactInfo).isNull()
        assertThat(roundTripped.retailerContactInfo).isNull()
    }

    @Test
    fun `ShippingCostEstimatorResponse round-trips through proto conversion`() {
        val cartCost = ShippingCostResult()
        val orderCost = ShippingCostResult()
        val original = ShippingCostEstimatorResponse(
            inferenceUnitToCostResult = mapOf(
                BrandShippingWindow(BrandAndShippingWindow(brandToken, shippingWindow)) to cartCost,
                BrandOrderUnit(brandOrderToken, brandToken, shippingWindow) to orderCost,
            ),
            shippingInferenceToken = "inf_token",
        )

        val roundTripped = original.toGetShippingEstimatesRequestResponse().toShippingCostEstimateResponse()

        assertThat(roundTripped.shippingInferenceToken).isEqualTo("inf_token")
        assertThat(roundTripped.brandShippingWindowToCostResult).hasSize(1)
        assertThat(roundTripped.brandShippingWindowToCostResult.values.single()).isEqualTo(cartCost)
        assertThat(roundTripped.brandOrderToCostResult!![brandOrderToken]).isEqualTo(orderCost)
    }
}
