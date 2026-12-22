package com.faire.shipping.fulfillment.service.shipbob

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.Transactor
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentQueries
import com.faire.shipping.proto.FulfillmentVendor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLMENT_INBOUND)

@Singleton
@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal class FulfillmentInboundStaleShipmentFinder @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
) {
    fun findPossiblyFinishedIds(brandToken: Token<BRAND>, idsAlreadyRefreshed: Set<String>): List<String> {
        val nonTerminalRowExternalIds = transactor.callReplicaReadOnly { session ->
            FulfillmentInboundShipmentQueries.findByBrandVendorAndStatuses(
                session = session,
                brandToken = brandToken,
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                statuses = InboundShipmentPollFilters.NON_TERMINAL_FAIRE_STATUSES,
                maxResults = InboundShipmentPollFilters.MAX_NON_TERMINAL_ROWS_PER_POLL_RUN,
            ).map { it.vendorId!! }
        }

        if (nonTerminalRowExternalIds.size >= InboundShipmentPollFilters.MAX_NON_TERMINAL_ROWS_PER_POLL_RUN) {
            logger.warn(
                message = "Inbound poll read hit its per-poll-run row cap; rows beyond the cap were not rechecked " +
                    "this poll run",
                metadata = CustomLogDetails.metadata(
                    "brandToken" to brandToken.id,
                    "maxRows" to InboundShipmentPollFilters.MAX_NON_TERMINAL_ROWS_PER_POLL_RUN,
                ),
            )
        }

        return nonTerminalRowExternalIds.filter { it !in idsAlreadyRefreshed }
    }
}
