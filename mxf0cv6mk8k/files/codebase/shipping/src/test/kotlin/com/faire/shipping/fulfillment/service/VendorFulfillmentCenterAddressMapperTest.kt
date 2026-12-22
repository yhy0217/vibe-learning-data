package com.faire.shipping.fulfillment.service

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Address
import com.faire.shipping.fulfillment.service.shipbob.ShipbobKnownReceivingFulfillmentCenters
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val MIDWEST_HUB_1 = ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS.first {
    it.externalId == "107"
}
private val MIDWEST_HUB_2 = ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS.first {
    it.externalId == "319"
}

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class VendorFulfillmentCenterAddressMapperTest {
    @Test
    fun `maps a complete WRO fulfillment center including windows timezone`() {
        val mappedAddress = VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_1)!!

        with(mappedAddress) {
            assertThat(name).isEqualTo("US (IL) Midwest Hub 1")
            assertThat(address1).isEqualTo("400 Smoke Tree Plaza")
            assertThat(address2).isEqualTo("Suite 100")
            assertThat(city).isEqualTo("North Aurora")
            assertThat(state).isEqualTo("IL")
            assertThat(postalCode).isEqualTo("60542")
            assertThat(country).isEqualTo("USA")
            assertThat(phoneNumber).isEqualTo("8444744726")
            assertThat(timeZone).isEqualTo("America/Chicago")
            assertThat(source).isEqualTo(Address.Source.ADMIN)
        }
    }

    @Test
    fun `maps midwest hub 2 suite line`() {
        val mappedAddress = VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_2)!!

        with(mappedAddress) {
            assertThat(name).isEqualTo("US (IL) Midwest Hub 2")
            assertThat(address1).isEqualTo("1998 Melissa Lane")
            assertThat(address2).isEqualTo("Suite 180")
            assertThat(city).isEqualTo("Aurora")
            assertThat(postalCode).isEqualTo("60506")
        }
    }

    @Test
    fun `known receiving hubs all map to addresses`() {
        for (vendorFulfillmentCenter in ShipbobKnownReceivingFulfillmentCenters.FULFILLMENT_CENTERS) {
            assertThat(VendorFulfillmentCenterAddressMapper.toAddressOrNull(vendorFulfillmentCenter))
                .describedAs("externalId=${vendorFulfillmentCenter.externalId}")
                .isNotNull()
        }
    }

    @Test
    fun `missing street zip or unparseable country skips address create`() {
        assertThat(VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_1.copy(address1 = null))).isNull()
        assertThat(VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_1.copy(address1 = "  "))).isNull()
        assertThat(VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_1.copy(zipCode = null))).isNull()
        assertThat(VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_1.copy(country = null))).isNull()
        assertThat(VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_1.copy(country = "QQ"))).isNull()
    }

    @Test
    fun `alpha-3 country codes are accepted`() {
        assertThat(VendorFulfillmentCenterAddressMapper.toAddressOrNull(MIDWEST_HUB_1.copy(country = "USA"))!!.country).isEqualTo("USA")
    }
}
