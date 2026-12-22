package com.faire.shipping.backfills.easypost_rates

import com.faire.common.Token
import com.faire.common.TokenType.ADDRESS
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.RETAILER
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.proto.data.Address
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ShippingRate
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.shipping.ShipWithFaireCarrierAccount
import com.faire.proto.shipping.api.GetShipWithFaireShippingRatesResponse
import com.faire.shipments.addresses.ShippingAddressService
import com.faire.shipments.addresses.data.ExpandedAddress
import com.faire.shipments.addresses.data.ValidatedAddresses
import com.faire.shipments.backend_views.DbMigratingShippingAddressView
import com.faire.shipments.backend_views.ShippingAddressQueries
import com.faire.shipments.cost_prediction.rates_assisted_cost.rates_assisted_shipping_cost_rules.ShippingRatesToRulesMapper
import com.faire.shipments.rates.GetSwfRatesForReportingRequest
import com.faire.shipments.service.ShipmentService
import com.faire.shipments.service.ShippingServiceException
import com.faire.shipments.ship_with_faire.ShipWithFaireService
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.eclipse.jetty.http.HttpStatus
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SHIPPING)
internal class BoEasyPostRateProcessorTest {
    private val brandToken = Token.generate<BRAND>()
    private val retailerToken = Token.generate<RETAILER>()
    private val boToken = Token.generate<BRAND_ORDER>()
    private val originToken = Token.generate<ADDRESS>()
    private val destinationToken = Token.generate<ADDRESS>()
    private val transactor = mockk<Transactor>()
    private val wireAdapter = mockk<WireAdapter>()
    private val shippingAddressService = mockk<ShippingAddressService>()
    private val shipWithFaireService = mockk<ShipWithFaireService>()
    private val shipmentService = mockk<ShipmentService>()
    private val requests = mutableListOf<GetSwfRatesForReportingRequest>()
    private val carrierIsInternal = mutableListOf<Boolean>()
    private val originEntity = mockk<DbMigratingShippingAddressView>()
    private val destinationEntity = mockk<DbMigratingShippingAddressView>()
    private val origin = address(originToken, "94103")
    private val destination = address(destinationToken, "11201")
    private val validatedAddresses = ValidatedAddresses(
        fromAddress = ExpandedAddress(origin, "", null, null),
        toAddress = ExpandedAddress(destination, "", null, null),
    )

    private val processor = BoEasyPostRateProcessor(
        clock = Clock(),
        transactor = transactor,
        wireAdapter = wireAdapter,
        shippingAddressService = shippingAddressService,
        shipWithFaireService = shipWithFaireService,
        shipmentService = shipmentService,
        shippingRatesToRulesMapper = ShippingRatesToRulesMapper(),
    )

    @BeforeEach
    fun setUp() {
        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            firstArg<KReadOnlySessionCall<Any>>().invoke(mockk(relaxed = true))
        }
        mockkObject(ShippingAddressQueries)
        every { ShippingAddressQueries.findByTokenOrNull(any(), originToken) } returns originEntity
        every { ShippingAddressQueries.findByTokenOrNull(any(), destinationToken) } returns destinationEntity
        every { wireAdapter.toWire(originEntity) } returns origin
        every { wireAdapter.toWire(destinationEntity) } returns destination
        every {
            shippingAddressService.getValidatedAddresses(brandToken, retailerToken, origin, destination)
        } returns validatedAddresses
        every { shipWithFaireService.getApplicableCarrierAccounts(any(), any(), any(), any(), any(), any()) } answers {
            carrierIsInternal += lastArg<Boolean>()
            listOf(mockk<ShipWithFaireCarrierAccount>())
        }
        every { shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(any()) } answers {
            requests += firstArg<GetSwfRatesForReportingRequest>()
            GetShipWithFaireShippingRatesResponse(
                rates = listOf(
                    ShippingRate(
                        carrierName = "UPS",
                        serviceName = "Ground",
                        cost = FaireMoney(amountCents = 1_000, currency = "USD"),
                        faireCost = FaireMoney(amountCents = 900, currency = "USD"),
                        listCost = FaireMoney(amountCents = 1_100, currency = "USD"),
                        retailCost = FaireMoney(amountCents = 1_200, currency = "USD"),
                    ),
                ),
            )
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(ShippingAddressQueries)
    }

    @Test
    fun `rates BO predictions through checkout estimate path and emits mapper features`() {
        val result = processor.process(requestRow())

        with(result) {
            assertThat(boToken).isEqualTo(this@BoEasyPostRateProcessorTest.boToken.id)
            assertThat(status).isEqualTo(BoEasyPostRateFailure.OK)
            assertThat(reason).isNull()
            assertThat(errorMessage).isNull()
            assertThat(features).containsEntry("v5_adjusted_min_rate", 1_000.0)
            assertThat(features).containsEntry("v5_adjusted_min_rate_plus_handling_fees", 1_150.0)
            assertThat(features).containsEntry("v5_list_max_rate", 1_100.0)
            assertThat(features).containsKeys("min_delivery_duration_days", "max_delivery_duration_days")
        }
        with(requests.single()) {
            assertThat(shouldFilter).isFalse()
            assertThat(parcels).hasSize(2)
            assertThat(parcels.map { it.weight!!.weightValue }).containsOnly(5.0)
        }
        assertThat(carrierIsInternal.single()).isFalse()
    }

    @Test
    fun `returns skipped validation error`() {
        val result = processor.process(requestRow().copy(brandCurrency = "not-a-currency"))

        assertThat(result.status).isEqualTo(BoEasyPostRateFailure.SKIPPED)
        assertThat(result.reason).isEqualTo("IllegalArgumentException")
        assertThat(result.errorMessage).isEqualTo("brand_currency must be a valid ISO-4217 currency code")
        assertThat(requests).isEmpty()
    }

    @Test
    fun `rejects a non-finite handling fee`() {
        val result = processor.process(requestRow().copy(handlingFeeCents = Double.NaN))

        assertThat(result.status).isEqualTo(BoEasyPostRateFailure.SKIPPED)
        assertThat(result.errorMessage).isEqualTo("handling_fee_cents must be a finite number when present")
        assertThat(requests).isEmpty()
    }

    @Test
    fun `does not pass isInternal into the carrier-account gate`() {
        val result = processor.process(requestRow().copy(isInternal = true))

        assertThat(result.status).isEqualTo(BoEasyPostRateFailure.OK)
        assertThat(carrierIsInternal.single()).isFalse()
        assertThat(requests.single().isInternal).isTrue()
    }

    @Test
    fun `skips when EasyPost returns no rates`() {
        every { shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(any()) } returns
            GetShipWithFaireShippingRatesResponse(rates = listOf())

        val result = processor.process(requestRow())

        assertThat(result.status).isEqualTo(BoEasyPostRateFailure.SKIPPED)
        assertThat(result.errorMessage).isEqualTo("EasyPost returned no rates")
    }

    @Test
    fun `retries when the EasyPost estimate call times out`() {
        every { shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(any()) } throws
            java.net.SocketTimeoutException("easypost")

        val result = processor.process(requestRow())

        assertThat(result.status).isEqualTo(BoEasyPostRateFailure.ERROR)
        assertThat(result.reason).isEqualTo("SocketTimeoutException")
    }

    @Test
    fun `skips remapped EasyPost 4xx and retries remapped 5xx`() {
        every { shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(any()) } throws
            ShippingServiceException(
                type = ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE,
                httpStatus = HttpStatus.Code.BAD_REQUEST,
            )

        assertThat(processor.process(requestRow()).status).isEqualTo(BoEasyPostRateFailure.SKIPPED)

        every { shipmentService.getShipWithFaireShippingRateEstimatesForCheckout(any()) } throws
            ShippingServiceException(
                type = ShippingServiceException.Type.VENDOR_ERROR_DISPLAY_MESSAGE,
                httpStatus = HttpStatus.Code.SERVICE_UNAVAILABLE,
            )

        assertThat(processor.process(requestRow()).status).isEqualTo(BoEasyPostRateFailure.ERROR)
    }

    private fun requestRow(): BoEasyPostRateRequestRow = BoEasyPostRateRequestRow(
        boToken = boToken.id,
        brandToken = brandToken.id,
        retailerToken = retailerToken.id,
        shipFromAddressToken = originToken.id,
        shippingAddressToken = destinationToken.id,
        brandCurrency = "USD",
        isInternal = false,
        boWeightPredictionLb = 10.0,
        boVolumePredictionCubicInches = 2_000.0,
        boNumberOfParcelsPrediction = 2.0,
        handlingFeeCents = 150.0,
    )

    private fun address(token: Token<ADDRESS>, postalCode: String): Address = Address(
        token = token.id,
        address1 = "123 Main St",
        city = "San Francisco",
        state = "CA",
        postalCode = postalCode,
        country = "USA",
        iso3CountryCode = ISO3166Alpha3.USA,
    )
}
