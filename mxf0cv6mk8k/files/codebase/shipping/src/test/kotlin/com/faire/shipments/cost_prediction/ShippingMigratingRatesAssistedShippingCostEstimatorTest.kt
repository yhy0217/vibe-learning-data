package com.faire.shipments.cost_prediction

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.proto.admin.RuleResult
import com.faire.proto.data.Address
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.shipments.VirtualPackerShippingCostModels
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.cost_prediction.rates_assisted_cost.OfflineRatesAssistedShippingCostPredictionRuleRunner
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineRatesAssistedShippingCostPredictionRuleRunner
import com.faire.shipments.cost_prediction.rates_assisted_cost.OnlineVirtualPackerModelResolver
import com.faire.shipments.cost_prediction.rates_assisted_cost.RatesAssistedShippingCostPredictionRuleParameter
import com.faire.shipments.data.ShippingCostAddressData
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingMigratingRatesAssistedShippingCostEstimatorTest {
    private val onlineRuleParameters = mutableListOf<RatesAssistedShippingCostPredictionRuleParameter>()
    private val onlineRuleRunner: OnlineRatesAssistedShippingCostPredictionRuleRunner = mockk(relaxed = true) {
        every { run(any(), any()) } answers {
            onlineRuleParameters.add(firstArg())
            listOf()
        }
    }
    private val offlineRuleParameters = mutableListOf<RatesAssistedShippingCostPredictionRuleParameter>()
    private val offlineRuleRunner: OfflineRatesAssistedShippingCostPredictionRuleRunner = mockk(relaxed = true) {
        every { run(any(), any()) } answers {
            offlineRuleParameters.add(firstArg())
            listOf()
        }
    }
    private val onlineVirtualPackerModelResolver: OnlineVirtualPackerModelResolver = mockk {
        every { servedModelFilenamePrefix(any()) } returns VirtualPackerShippingCostModels.live.modelFilenamePrefix
    }
    private val transactor = mockk<Transactor>()
    private val wireAdapter = mockk<WireAdapter>()

    private val estimator = ShippingMigratingRatesAssistedShippingCostEstimator(
        offlineRatesAssistedShippingCostPredictionRuleRunner = offlineRuleRunner,
        onlineRatesAssistedShippingCostPredictionRuleRunner = onlineRuleRunner,
        onlineVirtualPackerModelResolver = onlineVirtualPackerModelResolver,
        transactor = transactor,
        wireAdapter = wireAdapter,
    )

    private val retailerToken = "r_test".toToken<RETAILER>()
    private val brandToken = "b_test".toToken<BRAND>()
    private val originAddressToken = "a_origin".toToken<ADDRESS>()
    private val destinationAddressToken = "a_dest".toToken<ADDRESS>()
    private val originAddress = Address(
        token = "a_origin",
        iso3CountryCode = ISO3166Alpha3.USA,
        address1 = "742 Evergreen Terrace",
        city = "San Francisco",
        postalCode = "94103",
    )
    private val destinationAddress = Address(
        token = "a_dest",
        iso3CountryCode = ISO3166Alpha3.USA,
        address1 = "123 Main St",
        city = "Brooklyn",
        postalCode = "11201",
    )
    private val dbOriginAddress = mockk<DbMigratingShippingAddressView>()
    private val dbDestinationAddress = mockk<DbMigratingShippingAddressView>()
    private var replicaReadCount = 0

    @BeforeEach
    fun setup() {
        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            replicaReadCount++
            firstArg<KReadOnlySessionCall<Any>>().invoke(mockk(relaxed = true))
        }
        mockkObject(ShippingAddressQueries)
        every { ShippingAddressQueries.findByTokenOrNull(any(), originAddressToken) } returns dbOriginAddress
        every { ShippingAddressQueries.findByTokenOrNull(any(), destinationAddressToken) } returns dbDestinationAddress
        every { wireAdapter.toWire(dbOriginAddress) } returns originAddress
        every { wireAdapter.toWire(dbDestinationAddress) } returns destinationAddress
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ShippingAddressQueries)
    }

    @Test
    fun `estimate returns null when origin is missing`() {
        val parameter = makeParameter(
            originAddress = null,
            originAddressToken = null,
            brandCurrency = CurrencyUnit.USD,
            isInternal = false,
        )

        val result = estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(result).isNull()
        assertThat(onlineRuleParameters).isEmpty()
    }

    @Test
    fun `estimate returns null when destination is missing`() {
        val parameter = makeParameter(
            destinationAddress = null,
            shippingAddress = null,
            brandCurrency = CurrencyUnit.USD,
            isInternal = false,
        )

        val result = estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(result).isNull()
        assertThat(onlineRuleParameters).isEmpty()
    }

    @Test
    fun `estimate returns null with warn-log when brandCurrency is missing`() {
        val parameter = makeParameter(brandCurrency = null, isInternal = false)

        val result = estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(result).isNull()
        assertThat(onlineRuleParameters).isEmpty()
    }

    @Test
    fun `estimate returns null with warn-log when isInternal is missing`() {
        val parameter = makeParameter(brandCurrency = CurrencyUnit.USD, isInternal = null)

        val result = estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(result).isNull()
        assertThat(onlineRuleParameters).isEmpty()
    }

    @Test
    fun `estimate uses full parameter addresses without a database read`() {
        val parameter = makeParameter(brandCurrency = CurrencyUnit.USD, isInternal = false)

        estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(replicaReadCount).isEqualTo(0)
        assertThat(onlineRuleParameters.single().origin).isEqualTo(originAddress)
        assertThat(onlineRuleParameters.single().destination).isEqualTo(destinationAddress)
        assertThat(onlineRuleParameters.single().destination?.address1).isEqualTo("123 Main St")
    }

    @Test
    fun `async estimate loads street-bearing addresses from tokens when full addresses are absent`() {
        val parameter = makeParameter(
            brandCurrency = CurrencyUnit.USD,
            isInternal = false,
            originAddress = null,
            destinationAddress = null,
        )

        estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = false)

        assertThat(offlineRuleParameters.single().origin).isEqualTo(originAddress)
        assertThat(offlineRuleParameters.single().origin?.address1).isEqualTo("742 Evergreen Terrace")
        assertThat(offlineRuleParameters.single().destination).isEqualTo(destinationAddress)
        assertThat(offlineRuleParameters.single().destination?.address1).isEqualTo("123 Main St")
    }

    @Test
    fun `online estimate falls back to partial shippingAddress without a database read`() {
        val parameter = makeParameter(
            brandCurrency = CurrencyUnit.USD,
            isInternal = false,
            destinationAddress = null,
        )

        estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(replicaReadCount).isEqualTo(0)
        val destination = onlineRuleParameters.single().destination
        assertThat(destination).isNotNull()
        assertThat(destination?.address1).isNull()
    }

    @Test
    fun `async estimate skips when replica does not have addresses`() {
        every { ShippingAddressQueries.findByTokenOrNull(any(), originAddressToken) } returns null
        every { ShippingAddressQueries.findByTokenOrNull(any(), destinationAddressToken) } returns null
        val parameter = makeParameter(
            brandCurrency = CurrencyUnit.USD,
            isInternal = false,
            originAddress = null,
            destinationAddress = null,
        )

        val result = estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = false)

        assertThat(result).isNull()
        assertThat(offlineRuleParameters).isEmpty()
    }

    @Test
    fun `online estimate never loads addresses by token`() {
        val parameter = makeParameter(
            brandCurrency = CurrencyUnit.USD,
            isInternal = false,
            originAddress = null,
            destinationAddress = null,
        )

        val result = estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(replicaReadCount).isEqualTo(0)
        assertThat(result).isNull()
        assertThat(onlineRuleParameters).isEmpty()
    }

    @Test
    fun `estimate uses the served virtual packer prefix`() {
        every { onlineVirtualPackerModelResolver.servedModelFilenamePrefix(retailerToken) } returns
            VirtualPackerShippingCostModels.live.modelFilenamePrefix
        every { onlineRuleRunner.run(any(), any()) } answers {
            onlineRuleParameters.add(firstArg())
            listOf(
                RuleResult(
                    featureName = VirtualPackerShippingCostModels.live.modelFilenamePrefix,
                    featureValue = 333.0,
                ),
                RuleResult(
                    featureName = "${VirtualPackerShippingCostModels.live.modelFilenamePrefix}_not_served",
                    featureValue = 222.0,
                ),
            )
        }

        val result = estimator.estimate(
            makeParameter(brandCurrency = CurrencyUnit.USD, isInternal = false),
            baseShippingCostRuleResults = listOf(),
            online = true,
        )

        assertThat(result?.amountCents).isEqualTo(333L)
    }

    @Test
    fun `estimate forwards parameter brandCurrency and isInternal to the rule runner`() {
        val parameter = makeParameter(brandCurrency = CurrencyUnit.EUR, isInternal = true)

        estimator.estimate(parameter, baseShippingCostRuleResults = listOf(), online = true)

        assertThat(onlineRuleParameters.single().brandCurrency).isEqualTo(CurrencyUnit.EUR)
        assertThat(onlineRuleParameters.single().isInternal).isTrue()
    }

    private fun makeParameter(
        brandCurrency: CurrencyUnit?,
        isInternal: Boolean?,
        originAddress: Address? = this.originAddress,
        originAddressToken: Token<ADDRESS>? = this.originAddressToken,
        destinationAddress: Address? = this.destinationAddress,
        shippingAddress: ShippingCostAddressData? = ShippingCostAddressData(
            token = destinationAddressToken,
            country = Country.USA,
            state = null,
            city = "Brooklyn",
            postalCode = "11201",
            latLong = null,
            uspsType = null,
        ),
    ): ShippingCostPredictionRuleParameterV2 = ShippingCostPredictionRuleParameterV2(
        retailerToken = retailerToken,
        retailerCurrency = CurrencyUnit.USD,
        brandToken = brandToken,
        parentKey = "c_test",
        orderItemsInfo = listOf(),
        shippingAddress = shippingAddress,
        originAddress = originAddress,
        originAddressToken = originAddressToken,
        shipFromCountry = null,
        predictionTime = DateTime.parse("2026-04-29"),
        brandFeatures = null,
        brandRetailerCountryFeatures = null,
        brandCountryRetailerCountryFeatures = null,
        brandCountryBrandStateRetailerCountryRetailerStateFeatures = null,
        brandRetailerCountryStateCityFeatures = null,
        retailerCountryStateCityFeatures = null,
        productFeatures = mapOf(),
        productOptionFeatures = mapOf(),
        taxonomyTypeFeatures = mapOf(),
        topShippingAddressFeature = null,
        brandTopShipFromAddressInfo = null,
        isDeferred = false,
        shippingWindow = null,
        shippingInferenceToken = null,
        brandCurrency = brandCurrency,
        isInternal = isInternal,
        destinationAddress = destinationAddress,
    )
}
