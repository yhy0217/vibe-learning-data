package com.faire.shipping.fulfillment.endpoint

import com.faire.api.requireRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.common.toDateTime
import com.faire.common.toTokenOrNull
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.validateAndFillDefaults
import com.faire.proto.data.SortOrder
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.proto.shipping.ListInboundShipmentsRequest
import com.faire.proto.shipping.ListInboundShipmentsRequest.SortBy
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListFilter
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListSort
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentListSort.Column
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentInboundShipmentSearchTerms
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PageNumber

private const val DEFAULT_PAGE_SIZE = 50L
private const val MAX_PAGE_SIZE = 100L
private val VENDOR_ID_PREFIX = Regex("^(?:wro\\s*[#-]?|#)\\s*", RegexOption.IGNORE_CASE)
private val INBOUND_SHIPMENT_TOKEN_PREFIX = "${FULFILLMENT_INBOUND_SHIPMENT.prefix}_"
private val INBOUND_SHIPMENT_TOKEN_ID = Regex("[a-z0-9]{5,}")

@TagProductArea(ProductArea.FULFILLMENT_INBOUND)
internal object InboundShipmentListRequestConverter {
    fun toFilter(brandToken: Token<BRAND>, request: ListInboundShipmentsRequest): FulfillmentInboundShipmentListFilter {
        val createdAtOrAfter = request.createdFrom?.toDateTime()
        val createdBefore = request.createdTo?.toDateTime()
        requireRequest(createdAtOrAfter == null || createdBefore == null || !createdAtOrAfter.isAfter(createdBefore)) {
            "createdFrom must not be after createdTo"
        }
        return FulfillmentInboundShipmentListFilter(
            brandToken = brandToken,
            statuses = (request.statuses.toSet() - Status.STATUS_UNKNOWN).ifEmpty { null },
            createdAtOrAfter = createdAtOrAfter,
            createdBefore = createdBefore,
            search = toSearchTerms(request.query),
        )
    }

    fun toSort(request: ListInboundShipmentsRequest): FulfillmentInboundShipmentListSort = FulfillmentInboundShipmentListSort(
        column = when (request.sortBy) {
            SortBy.EXPECTED_ARRIVAL -> Column.EXPECTED_ARRIVAL_DATE
            SortBy.CREATED, SortBy.SORT_BY_UNKNOWN, null -> Column.CREATED_AT
        },
        descending = request.sortOrder != SortOrder.ASC,
    )

    fun toPage(request: ListInboundShipmentsRequest): Page {
        val pagination = request.paginationData.validateAndFillDefaults(
            defaultPageSize = DEFAULT_PAGE_SIZE,
            maxPageSize = MAX_PAGE_SIZE,
        )
        return PageNumber.oneIndexed(pagination.pageNumber!!) / pagination.pageSize!!
    }

    private fun toSearchTerms(query: String?): FulfillmentInboundShipmentSearchTerms? {
        val trimmed = query?.trim().orEmpty()
        if (trimmed.isEmpty()) return null

        return FulfillmentInboundShipmentSearchTerms(
            vendorId = vendorIdCandidate(trimmed),
            inboundShipmentToken = inboundShipmentTokenCandidate(trimmed),
        )
    }

    private fun vendorIdCandidate(query: String): String? =
        query.replaceFirst(VENDOR_ID_PREFIX, "").takeIf { it.isNotEmpty() && it.all(Char::isDigit) }

    private fun inboundShipmentTokenCandidate(query: String): Token<FULFILLMENT_INBOUND_SHIPMENT>? {
        val id = query.removePrefix("#").lowercase().removePrefix(INBOUND_SHIPMENT_TOKEN_PREFIX)
        return if (INBOUND_SHIPMENT_TOKEN_ID.matches(id)) (INBOUND_SHIPMENT_TOKEN_PREFIX + id).toTokenOrNull() else null
    }
}
