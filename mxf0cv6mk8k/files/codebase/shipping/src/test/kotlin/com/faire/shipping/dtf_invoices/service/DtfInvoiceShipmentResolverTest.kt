package com.faire.shipping.dtf_invoices.service

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Shipment.FulfillmentMethod
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_ON_YOUR_OWN
import com.faire.proto.data.Shipment.FulfillmentMethod.SHIP_WITH_FAIRE
import com.faire.proto.data.Shipment.FulfillmentMethod.THIRD_PARTY_BILLING
import com.faire.shipments.ShipmentCarrier
import com.faire.shipping.persistence.queries.ShipmentTrackingCodeMatch
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.Test

private const val TRACKING_CODE = "1Z999AA123456784"
private const val OTHER_TRACKING_CODE = "1Z999AA123456785"

private val CREATED_AT = DateTime.parse("2026-09-01T00:00:00Z")

@TagProductArea(ProductArea.DUTIES)
internal class DtfInvoiceShipmentResolverTest {
    @Test
    fun `resolves a code matching exactly one shipment of the invoicing carrier`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        val resolutions = resolve(mapOf(TRACKING_CODE to setOf(match(shipmentToken, ShipmentCarrier.UPS_DAP))))

        assertThat(resolutions)
            .isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Resolved(shipmentToken)))
    }

    @Test
    fun `reports a code the query returned nothing for as no match`() {
        val resolutions = resolve(mapOf())

        assertThat(resolutions).isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.NoMatch))
    }

    @Test
    fun `reports a code matching only other carriers' shipments as a carrier mismatch`() {
        val resolutions = resolve(
            mapOf(TRACKING_CODE to setOf(match(Token.generate(), ShipmentCarrier.USPS))),
        )

        assertThat(resolutions).isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.CarrierMismatch))
    }

    @Test
    fun `reports a code matching a shipment with no provider as a carrier mismatch`() {
        val resolutions = resolve(mapOf(TRACKING_CODE to setOf(match(Token.generate(), null))))

        assertThat(resolutions).isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.CarrierMismatch))
    }

    @Test
    fun `reports a code matching several in-carrier shipments as ambiguous`() {
        val resolutions = resolve(
            mapOf(
                TRACKING_CODE to setOf(
                    match(Token.generate(), ShipmentCarrier.UPS),
                    match(Token.generate(), ShipmentCarrier.UPS_SUREPOST),
                ),
            ),
        )

        assertThat(resolutions).isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Ambiguous))
    }

    @Test
    fun `resolves a code matching several shipments when only one is in-carrier`() {
        val upsShipmentToken = Token.generate<SHIPMENT>()

        val resolutions = resolve(
            mapOf(
                TRACKING_CODE to setOf(
                    match(upsShipmentToken, ShipmentCarrier.UPS_DAP),
                    match(Token.generate(), ShipmentCarrier.USPS),
                ),
            ),
        )

        assertThat(resolutions)
            .isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Resolved(upsShipmentToken)))
    }

    @Test
    fun `reports a code matching only non Ship With Faire shipments of the invoicing carrier as non SWF`() {
        val resolutions = resolve(
            mapOf(
                TRACKING_CODE to setOf(
                    match(Token.generate(), ShipmentCarrier.UPS, fulfillmentMethod = SHIP_ON_YOUR_OWN),
                    match(Token.generate(), ShipmentCarrier.UPS, fulfillmentMethod = THIRD_PARTY_BILLING),
                ),
            ),
        )

        assertThat(resolutions).isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.NonSwf))
    }

    @Test
    fun `reports a code whose only Ship With Faire match belongs to another carrier as non SWF`() {
        val resolutions = resolve(
            mapOf(
                TRACKING_CODE to setOf(
                    match(Token.generate(), ShipmentCarrier.USPS),
                    match(Token.generate(), ShipmentCarrier.UPS, fulfillmentMethod = SHIP_ON_YOUR_OWN),
                ),
            ),
        )

        assertThat(resolutions).isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.NonSwf))
    }

    @Test
    fun `resolves a code matching several in-carrier shipments when only one is Ship With Faire`() {
        val swfShipmentToken = Token.generate<SHIPMENT>()

        val resolutions = resolve(
            mapOf(
                TRACKING_CODE to setOf(
                    match(swfShipmentToken, ShipmentCarrier.UPS),
                    match(Token.generate(), ShipmentCarrier.UPS, fulfillmentMethod = SHIP_ON_YOUR_OWN),
                ),
            ),
        )

        assertThat(resolutions)
            .isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Resolved(swfShipmentToken)))
    }

    @Test
    fun `reports a FedEx code matching several Ship With Faire shipments as ambiguous`() {
        val resolutions = resolve(
            matchesByTrackingCode = mapOf(
                TRACKING_CODE to setOf(
                    match(Token.generate(), ShipmentCarrier.FEDEX),
                    match(Token.generate(), ShipmentCarrier.FEDEX, createdAt = CREATED_AT.plusDays(1)),
                ),
            ),
            invoiceFormat = DtfInvoiceFormat.FEDEX,
        )

        assertThat(resolutions).isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Ambiguous))
    }

    @Test
    fun `resolves a DHL code matching several Ship With Faire shipments to the most recently created`() {
        val newestShipmentToken = Token.generate<SHIPMENT>()

        val resolutions = resolve(
            matchesByTrackingCode = mapOf(
                TRACKING_CODE to setOf(
                    match(Token.generate(), ShipmentCarrier.DHL_EXPRESS),
                    match(newestShipmentToken, ShipmentCarrier.DHL_EXPRESS, createdAt = CREATED_AT.plusDays(2)),
                    match(Token.generate(), ShipmentCarrier.DHL_EXPRESS, createdAt = CREATED_AT.plusDays(1)),
                ),
            ),
            invoiceFormat = DtfInvoiceFormat.DHL,
        )

        assertThat(resolutions)
            .isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Resolved(newestShipmentToken)))
    }

    @Test
    fun `resolves a DHL code to its Ship With Faire shipment even when a newer non SWF one matches`() {
        val swfShipmentToken = Token.generate<SHIPMENT>()

        val resolutions = resolve(
            matchesByTrackingCode = mapOf(
                TRACKING_CODE to setOf(
                    match(swfShipmentToken, ShipmentCarrier.DHL_EXPRESS),
                    match(
                        Token.generate(),
                        ShipmentCarrier.DHL_EXPRESS,
                        fulfillmentMethod = SHIP_ON_YOUR_OWN,
                        createdAt = CREATED_AT.plusDays(1),
                    ),
                ),
            ),
            invoiceFormat = DtfInvoiceFormat.DHL,
        )

        assertThat(resolutions)
            .isEqualTo(mapOf(TRACKING_CODE to DtfInvoiceShipmentResolution.Resolved(swfShipmentToken)))
    }

    @Test
    fun `resolves a DHL code to the same shipment whatever order equally recent matches arrive in`() {
        val first = match(Token.generate(), ShipmentCarrier.DHL_EXPRESS)
        val second = match(Token.generate(), ShipmentCarrier.DHL_EXPRESS)

        val forward = resolve(mapOf(TRACKING_CODE to linkedSetOf(first, second)), DtfInvoiceFormat.DHL)
        val reversed = resolve(mapOf(TRACKING_CODE to linkedSetOf(second, first)), DtfInvoiceFormat.DHL)

        assertThat(forward).isEqualTo(reversed)
    }

    @Test
    fun `gives every requested code an outcome`() {
        val shipmentToken = Token.generate<SHIPMENT>()

        val resolutions = DtfInvoiceShipmentResolver.resolveShipmentMatches(
            normalizedTrackingCodes = listOf(TRACKING_CODE, OTHER_TRACKING_CODE),
            matchesByTrackingCode = mapOf(TRACKING_CODE to setOf(match(shipmentToken, ShipmentCarrier.UPS))),
            invoiceFormat = DtfInvoiceFormat.UPS,
        )

        assertThat(resolutions).isEqualTo(
            mapOf(
                TRACKING_CODE to DtfInvoiceShipmentResolution.Resolved(shipmentToken),
                OTHER_TRACKING_CODE to DtfInvoiceShipmentResolution.NoMatch,
            ),
        )
    }

    private fun resolve(
        matchesByTrackingCode: Map<String, Set<ShipmentTrackingCodeMatch>>,
        invoiceFormat: DtfInvoiceFormat = DtfInvoiceFormat.UPS,
    ): Map<String, DtfInvoiceShipmentResolution> = DtfInvoiceShipmentResolver.resolveShipmentMatches(
        normalizedTrackingCodes = listOf(TRACKING_CODE),
        matchesByTrackingCode = matchesByTrackingCode,
        invoiceFormat = invoiceFormat,
    )

    private fun match(
        shipmentToken: Token<SHIPMENT>,
        provider: ShipmentCarrier?,
        fulfillmentMethod: FulfillmentMethod = SHIP_WITH_FAIRE,
        createdAt: DateTime = CREATED_AT,
    ): ShipmentTrackingCodeMatch = ShipmentTrackingCodeMatch(
        shipmentToken = shipmentToken,
        provider = provider,
        fulfillmentMethod = fulfillmentMethod,
        createdAt = createdAt,
    )
}
