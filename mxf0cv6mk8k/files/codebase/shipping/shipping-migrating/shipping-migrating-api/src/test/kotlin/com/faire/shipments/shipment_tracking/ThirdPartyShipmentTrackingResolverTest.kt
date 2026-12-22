package com.faire.shipments.shipment_tracking

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shipping.api.ShipmentTracker.ShipmentTrackingCarrier
import com.faire.shipments.ShipmentCarrier
import com.faire.shipments.shipment_tracking.ThirdPartyShipmentTrackingResolver.carrierToThirdPartyTrackingUrlMap
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.URI

@TagProductArea(ProductArea.SHIPPING)
internal class ThirdPartyShipmentTrackingResolverTest {
    @Test
    fun `DHL eCommerce resolves to DHL's cross-division tracking page`() {
        val url = ThirdPartyShipmentTrackingResolver.resolveThirdPartyTrackingUrl(
            ShipmentTrackingCarrier.DHL_ECOMMERCE,
            "JVGL06380125001253182472",
        )

        assertThat(url).isEqualTo(
            "https://www.dhl.com/tracking?tracking-id=JVGL06380125001253182472",
        )
    }

    @Test
    fun `DHL Express resolves to DHL's cross-division tracking page`() {
        val url = ThirdPartyShipmentTrackingResolver.resolveThirdPartyTrackingUrl(ShipmentTrackingCarrier.DHL_EXPRESS, "1234567890")

        assertThat(url).isEqualTo("https://www.dhl.com/tracking?tracking-id=1234567890")
    }

    @Test
    fun `no carrier links to a region-specific DHL portal`() {
        val dhlTemplates = carrierToThirdPartyTrackingUrlMap.values.filter { it.contains("dhl", ignoreCase = true) }

        assertThat(dhlTemplates).isNotEmpty()
        assertThat(dhlTemplates).allSatisfy { template ->
            assertThat(URI(template.format("TRACKING_CODE")).host).isEqualTo("www.dhl.com")
        }
    }

    @Test
    fun `every third-party template builds a single https tracking URL`() {
        assertThat(carrierToThirdPartyTrackingUrlMap).isNotEmpty()
        assertThat(carrierToThirdPartyTrackingUrlMap.values).allSatisfy { template ->
            assertThat(template.split("%s"))
                .describedAs("template '%s' must contain exactly one tracking code placeholder", template)
                .hasSize(2)

            val uri = URI(template.format("TRACKING_CODE"))
            assertThat(uri.scheme).describedAs("template '%s' must be https", template).isEqualTo("https")
            assertThat(uri.host).describedAs("template '%s' must have a host", template).isNotBlank()
        }
    }

    @Test
    fun `UPS FedEx and USPS resolve to direct carrier tracking pages`() {
        assertThat(ThirdPartyShipmentTrackingResolver.resolveThirdPartyTrackingUrl(ShipmentTrackingCarrier.UPS, "1Z999AA10123456784"))
            .isEqualTo("https://www.ups.com/track?tracknum=1Z999AA10123456784")
        assertThat(ThirdPartyShipmentTrackingResolver.resolveThirdPartyTrackingUrl(ShipmentTrackingCarrier.FEDEX, "449044304137821"))
            .isEqualTo("https://www.fedex.com/fedextrack/?trknbr=449044304137821")
        assertThat(ThirdPartyShipmentTrackingResolver.resolveThirdPartyTrackingUrl(ShipmentTrackingCarrier.USPS, "9400111899223397861182"))
            .isEqualTo("https://tools.usps.com/go/TrackConfirmAction?qtc_tLabels1=9400111899223397861182")
    }

    @Test
    fun `carriers without a third-party page have no tracking URL`() {
        val url = ThirdPartyShipmentTrackingResolver.resolveThirdPartyTrackingUrl(ShipmentTrackingCarrier.CANPAR, "1234567890")

        assertThat(url).isNull()
    }

    @Test
    fun `brand-provided carrier names are matched ignoring case, whitespace and punctuation`() {
        assertThat(ThirdPartyShipmentTrackingResolver.resolveCarrierFromBrandProvidedName("Australia Post"))
            .isEqualTo(ShipmentTrackingCarrier.AUSTRALIA_POST)
        assertThat(ThirdPartyShipmentTrackingResolver.resolveCarrierFromBrandProvidedName("australiapost"))
            .isEqualTo(ShipmentTrackingCarrier.AUSTRALIA_POST)
        assertThat(ThirdPartyShipmentTrackingResolver.resolveCarrierFromBrandProvidedName("Colissimo."))
            .isEqualTo(ShipmentTrackingCarrier.COLISSIMO)
    }

    @Test
    fun `unknown brand-provided carrier names resolve to null`() {
        assertThat(ThirdPartyShipmentTrackingResolver.resolveCarrierFromBrandProvidedName("Royal Mail")).isNull()
        assertThat(ThirdPartyShipmentTrackingResolver.resolveCarrierFromBrandProvidedName(null)).isNull()
    }

    @Test
    fun `normalizeToShipmentTrackingCarrier maps UPS family to UPS`() {
        assertThat(ThirdPartyShipmentTrackingResolver.normalizeToShipmentTrackingCarrier(ShipmentCarrier.UPS))
            .isEqualTo(ShipmentTrackingCarrier.UPS)
        assertThat(ThirdPartyShipmentTrackingResolver.normalizeToShipmentTrackingCarrier(ShipmentCarrier.UPS_DAP))
            .isEqualTo(ShipmentTrackingCarrier.UPS)
        assertThat(ThirdPartyShipmentTrackingResolver.normalizeToShipmentTrackingCarrier(ShipmentCarrier.UPS_SUREPOST))
            .isEqualTo(ShipmentTrackingCarrier.UPS)
    }

    @Test
    fun `normalizeToShipmentTrackingCarrier maps standard carriers by name`() {
        assertThat(ThirdPartyShipmentTrackingResolver.normalizeToShipmentTrackingCarrier(ShipmentCarrier.FEDEX))
            .isEqualTo(ShipmentTrackingCarrier.FEDEX)
        assertThat(ThirdPartyShipmentTrackingResolver.normalizeToShipmentTrackingCarrier(ShipmentCarrier.DHL_ECOMMERCE))
            .isEqualTo(ShipmentTrackingCarrier.DHL_ECOMMERCE)
    }

    @Test
    fun `normalizeToShipmentTrackingCarrier returns null for null carrier`() {
        assertThat(ThirdPartyShipmentTrackingResolver.normalizeToShipmentTrackingCarrier(null)).isNull()
    }
}
