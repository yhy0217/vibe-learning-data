package com.faire.shipments.service

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.NoopStringTranslator
import com.faire.localization.StringTranslator
import com.faire.proto.data.RetailerPalletPreference
import com.faire.proto.data.RetailerPalletPreference.ACCEPTED
import com.faire.proto.data.RetailerPalletPreference.DECLINED
import com.faire.proto.data.Shipment.ShipmentType
import com.faire.proto.shipping.ThirdPartyBillingProfile
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.proto.shipping.api.ShippingCarrierOption
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.third_party_billing.ThirdPartyBillingProfileService
import com.faire.shipments.toShipmentTrackingCarrier
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.io.IOException

@TagProductArea(ProductArea.SHIPPING)
internal class RealShippingCarrierOptionsServiceTest {
    private val stringTranslator: StringTranslator = NoopStringTranslator()
    private val thirdPartyBillingProfileService = mockk<ThirdPartyBillingProfileService>()
    private val shippingCarrierOptionsService = RealShippingCarrierOptionsService(
        stringTranslator = stringTranslator,
        thirdPartyBillingProfileService = thirdPartyBillingProfileService,
    )

    @Test
    fun `getShipmentTrackingCarrier matches the tracking carrier enum name case-insensitively`() {
        assertThat(shippingCarrierOptionsService.getShipmentTrackingCarrier("ups"))
            .isEqualTo(ShipmentTrackingCarrier.UPS)
    }

    @Test
    fun `getShipmentTrackingCarrier falls back to the EasyPost carrier name`() {
        assertThat(shippingCarrierOptionsService.getShipmentTrackingCarrier("FedEx"))
            .isEqualTo(ShipmentTrackingCarrier.FEDEX)
    }

    @Test
    fun `getShipmentTrackingCarrier returns null for an unknown carrier`() {
        assertThat(shippingCarrierOptionsService.getShipmentTrackingCarrier("not-a-carrier")).isNull()
    }

    @Test
    fun `getBrandShippingCarrierOptions returns only standard options without a brand or ship from country`() {
        val carrierOptions = shippingCarrierOptionsService.getBrandShippingCarrierOptions(
            brandToken = null,
            shipFromCountry = null,
        )

        assertThat(carrierOptions).isEqualTo(
            ShipmentCarrier.getStandardCarrierOptions(shipFromCountry = null, stringTranslator = stringTranslator),
        )
    }

    @ParameterizedTest
    @EnumSource(names = ["FEDEX", "UPS"])
    fun `getBrandShippingCarrierOptions prepends parcel-only third party billing options for active profiles`(
        carrier: ShipmentCarrier,
    ) {
        val brandToken = Token.generate<BRAND>()
        every { thirdPartyBillingProfileService.getActiveThirdPartyBillingProfiles(brandToken) } returns listOf(
            ThirdPartyBillingProfile(carrier = carrier.name),
        )

        val carrierOptions = shippingCarrierOptionsService.getBrandShippingCarrierOptions(
            brandToken = brandToken,
            shipFromCountry = Country.USA,
        )

        with(carrierOptions.first()) {
            assertThat(isThirdPartyBilling).isTrue()
            assertThat(shippingCarrier?.shippingCarrierType).isEqualTo(carrier.toShipmentTrackingCarrier())
            assertThat(shippingCarrier?.shipmentTypes).containsExactly(ShipmentType.PARCEL)
        }
        assertThat(carrierOptions.drop(1)).isEqualTo(
            ShipmentCarrier.getStandardCarrierOptions(shipFromCountry = Country.USA, stringTranslator = stringTranslator),
        )
    }

    @Test
    fun `getAdditionalSoyoCarrierOptions excludes LaserShip`() {
        val carrierOptions = shippingCarrierOptionsService.getAdditionalSoyoCarrierOptions(Country.USA)

        assertThat(carrierOptions).isEqualTo(
            ShipmentCarrier.getAdditionalSoyoCarrierOptions(
                shipFromCountry = Country.USA,
                stringTranslator = stringTranslator,
            ),
        )
        assertThat(carrierOptions.mapNotNull { it.shippingCarrier?.shippingCarrierType })
            .doesNotContain(ShipmentTrackingCarrier.LASER_SHIP)
    }

    @Test
    fun `getPalletShippingCarrierOptions returns pallet carriers for an eligible brand the retailer accepts`() {
        assertThat(getPalletShippingCarrierOptionsForEligibleBrand { ACCEPTED })
            .isNotEmpty()
            .isEqualTo(ShipmentCarrier.getPalletCarrierOptions(stringTranslator))
    }

    @Test
    fun `getPalletShippingCarrierOptions returns no carriers when the retailer declines pallets`() {
        assertThat(getPalletShippingCarrierOptionsForEligibleBrand { DECLINED }).isEmpty()
    }

    @Test
    fun `getPalletShippingCarrierOptions returns no carriers when the retailer pallet preference lookup fails`() {
        assertThat(getPalletShippingCarrierOptionsForEligibleBrand { throw IOException("timeout") }).isEmpty()
    }

    @Test
    fun `getPalletShippingCarrierOptions skips the retailer pallet preference lookup when the brand is not eligible`() {
        var lookups = 0

        val carrierOptions = shippingCarrierOptionsService.getPalletShippingCarrierOptions(
            brandToken = Token.generate<BRAND>(),
            isBrandPalletShippingEligible = false,
        ) {
            lookups++
            ACCEPTED
        }

        assertThat(carrierOptions).isEmpty()
        assertThat(lookups).isEqualTo(0)
    }

    private fun getPalletShippingCarrierOptionsForEligibleBrand(
        loadRetailerPalletPreference: () -> RetailerPalletPreference?,
    ): List<ShippingCarrierOption> {
        return shippingCarrierOptionsService.getPalletShippingCarrierOptions(
            brandToken = Token.generate<BRAND>(),
            isBrandPalletShippingEligible = true,
            loadRetailerPalletPreference = loadRetailerPalletPreference,
        )
    }
}
