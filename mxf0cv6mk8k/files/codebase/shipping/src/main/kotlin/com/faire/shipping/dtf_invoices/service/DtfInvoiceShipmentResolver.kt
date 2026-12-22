package com.faire.shipping.dtf_invoices.service

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.proto.data.Shipment
import com.faire.shipping.persistence.queries.ShipmentTrackingCodeMatch

internal object DtfInvoiceShipmentResolver {
    /**
     * Decides, for every tracking code the invoice asked about, which shipment its charges belong to.
     *
     * Matches are narrowed to the invoicing carrier first and then to Ship With Faire, before the [invoiceFormat]'s
     * [DtfInvoiceMultipleMatchPolicy] decides between whatever is left. A code matching several shipments of which
     * only one survives both filters resolves rather than dropping as ambiguous. Apart from a format that takes the
     * most recent match, a code that still matches zero or several shipments is never guessed at.
     */
    fun resolveShipmentMatches(
        normalizedTrackingCodes: Collection<String>,
        matchesByTrackingCode: Map<String, Set<ShipmentTrackingCodeMatch>>,
        invoiceFormat: DtfInvoiceFormat,
    ): Map<String, DtfInvoiceShipmentResolution> = normalizedTrackingCodes.associateWith { trackingCode ->
        resolve(matchesByTrackingCode[trackingCode].orEmpty(), invoiceFormat)
    }

    private fun resolve(
        matches: Set<ShipmentTrackingCodeMatch>,
        invoiceFormat: DtfInvoiceFormat,
    ): DtfInvoiceShipmentResolution {
        val inCarrier = matches.filter { it.provider in invoiceFormat.matchableProviders }
        val shipWithFaire = inCarrier.filter { it.fulfillmentMethod == Shipment.FulfillmentMethod.SHIP_WITH_FAIRE }
        val chosen = when (invoiceFormat.multipleMatchPolicy) {
            DtfInvoiceMultipleMatchPolicy.REQUIRE_UNIQUE -> shipWithFaire.singleOrNull()
            DtfInvoiceMultipleMatchPolicy.MOST_RECENT -> shipWithFaire.maxWithOrNull(BY_CREATION_TIME)
        }
        return when {
            matches.isEmpty() -> DtfInvoiceShipmentResolution.NoMatch
            inCarrier.isEmpty() -> DtfInvoiceShipmentResolution.CarrierMismatch
            shipWithFaire.isEmpty() -> DtfInvoiceShipmentResolution.NonSwf
            chosen == null -> DtfInvoiceShipmentResolution.Ambiguous
            else -> DtfInvoiceShipmentResolution.Resolved(chosen.shipmentToken)
        }
    }

    private val BY_CREATION_TIME: Comparator<ShipmentTrackingCodeMatch> =
        compareBy({ it.createdAt }, { it.shipmentToken.id })
}

internal sealed interface DtfInvoiceShipmentResolution {
    data class Resolved(val shipmentToken: Token<SHIPMENT>) : DtfInvoiceShipmentResolution

    sealed interface Unresolved : DtfInvoiceShipmentResolution

    data object NoMatch : Unresolved

    data object CarrierMismatch : Unresolved

    data object NonSwf : Unresolved

    data object Ambiguous : Unresolved
}
