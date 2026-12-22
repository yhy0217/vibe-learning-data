package com.faire.shipping.fulfillment.service

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.FULFILLMENT_INBOUND))

internal object InboundShipmentPageCountResolver {
    private const val FIRST_PAGE = 1
    private const val MISSING_PAGE_COUNT_LOG_KEY = "inbound-shipment-list-missing-page-count"

    fun resolveLastPage(brandToken: Token<BRAND>, firstPage: FulfillmentInboundShipmentListPage): Int {
        val pageCount = firstPage.pageCount
        if (pageCount == null) {
            check(firstPage.inboundShipments.size < firstPage.pageSize) {
                "ShipBob returned neither Total-Pages nor Total-Count for brand ${brandToken.id} on a full " +
                    "first page, so the remaining pages are unknown"
            }
            slowLogger.warn(
                key = MISSING_PAGE_COUNT_LOG_KEY,
                messageSupplier = {
                    "ShipBob omitted the receiving Total-Pages and Total-Count headers; " +
                        "the first page was short so it is the only page"
                },
                metadataSupplier = {
                    CustomLogDetails.metadata(
                        "brandToken" to brandToken.id,
                        "firstPageShipmentCount" to firstPage.inboundShipments.size,
                    )
                },
            )
        }
        return (pageCount ?: FIRST_PAGE).coerceAtLeast(FIRST_PAGE)
    }
}
