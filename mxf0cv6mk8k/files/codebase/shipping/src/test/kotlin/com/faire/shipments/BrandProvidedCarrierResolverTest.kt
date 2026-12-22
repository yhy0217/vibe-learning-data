package com.faire.shipments

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment
import com.faire.shipments.factory.BrandProvidedCarrierResolver
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

@TagProductArea(ProductArea.SHIPPING)
internal class BrandProvidedCarrierResolverTest {
    @ParameterizedTest
    @ValueSource(strings = ["AAACOOPER", "aaacooper", "AAA Cooper", "AAA_COOPER", " AAACooper "])
    fun `resolves a typed pallet carrier name for a pallet shipment`(name: String) {
        assertThat(resolve(Shipment.ShipmentType.PALLET, name)).isEqualTo(ShipmentCarrier.AAA_COOPER)
    }

    @ParameterizedTest
    @ValueSource(strings = ["FedEx", "fedex", "FEDEX", " FedEx "])
    fun `resolves a typed parcel carrier name for a parcel shipment`(name: String) {
        assertThat(resolve(Shipment.ShipmentType.PARCEL, name)).isEqualTo(ShipmentCarrier.FEDEX)
    }

    @Test
    fun `resolves parcel carriers by EasyPost and display name`() {
        assertThat(resolve(Shipment.ShipmentType.PARCEL, "CanadaPost")).isEqualTo(ShipmentCarrier.CANADA_POST)
        assertThat(resolve(Shipment.ShipmentType.PARCEL, "Canada Post")).isEqualTo(ShipmentCarrier.CANADA_POST)
        assertThat(resolve(Shipment.ShipmentType.PARCEL, "UPS")).isEqualTo(ShipmentCarrier.UPS)
    }

    @Test
    fun `keeps an explicit provider`() {
        assertThat(
            BrandProvidedCarrierResolver.resolve(
                shipmentType = Shipment.ShipmentType.PALLET,
                provider = ShipmentCarrier.FEDEX,
                brandProvidedShippingProviderName = "AAACOOPER",
            ),
        ).isEqualTo(ShipmentCarrier.FEDEX)
    }

    @Test
    fun `does not resolve for an unknown or missing shipment type`() {
        assertThat(resolve(Shipment.ShipmentType.SHIPMENT_TYPE_UNKNOWN, "FedEx")).isNull()
        assertThat(resolve(null, "FedEx")).isNull()
    }

    @Test
    fun `does not resolve a pallet-only carrier for a parcel shipment`() {
        assertThat(resolve(Shipment.ShipmentType.PARCEL, "AAACOOPER")).isNull()
    }

    @Test
    fun `does not resolve a parcel-only carrier for a pallet shipment`() {
        assertThat(resolve(Shipment.ShipmentType.PALLET, "USPS")).isNull()
    }

    @Test
    fun `does not resolve Faire-managed UPS carriers`() {
        assertThat(resolve(Shipment.ShipmentType.PARCEL, "UPSDAPPLATFORM")).isNull()
        assertThat(resolve(Shipment.ShipmentType.PARCEL, "UPS SurePost")).isNull()
    }

    @Test
    fun `does not resolve unknown or blank names`() {
        assertThat(resolve(Shipment.ShipmentType.PARCEL, "Bob's Couriers")).isNull()
        assertThat(resolve(Shipment.ShipmentType.PALLET, "Bob's Trucking")).isNull()
        assertThat(resolve(Shipment.ShipmentType.PARCEL, " ")).isNull()
        assertThat(resolve(Shipment.ShipmentType.PARCEL, null)).isNull()
    }

    private fun resolve(shipmentType: Shipment.ShipmentType?, name: String?): ShipmentCarrier? {
        return BrandProvidedCarrierResolver.resolve(
            shipmentType = shipmentType,
            provider = null,
            brandProvidedShippingProviderName = name,
        )
    }
}
