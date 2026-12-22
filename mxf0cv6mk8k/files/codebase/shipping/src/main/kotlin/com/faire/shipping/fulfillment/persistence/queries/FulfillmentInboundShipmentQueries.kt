package com.faire.shipping.fulfillment.persistence.queries

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_INBOUND_SHIPMENT
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.shipping.InboundShipmentCreatedVia.CreatedVia
import com.faire.proto.shipping.InboundShipmentStatus.Status
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipment
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentTable
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentInboundShipmentTableDef
import com.faire.shipping.proto.FulfillmentVendor
import com.faire.yawn.criteria.query.EntityYawnQueryScope
import com.faire.yawn.pagination.Page
import com.faire.yawn.pagination.PaginationResult
import com.faire.yawn.project.YawnPathProvider
import com.faire.yawn.project.YawnProjections
import com.faire.yawn.query.YawnLockMode
import com.faire.yawn.query.YawnQueryOrder
import com.faire.yawn.query.YawnQueryOrder.Direction
import com.faire.yawn.query.YawnRestrictions
import org.hibernate.NullPrecedence
import org.joda.time.LocalDate

object FulfillmentInboundShipmentQueries :
    EntityWithTokenQueries<DbFulfillmentInboundShipment, FULFILLMENT_INBOUND_SHIPMENT>(
        DbFulfillmentInboundShipment::class.java,
    ) {
    fun singleOrNullByVendorAndVendorId(
        session: ReadSession,
        fulfillmentVendor: FulfillmentVendor,
        vendorId: String,
    ): DbFulfillmentInboundShipment? {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addEq(inboundShipments.fulfillmentVendor, fulfillmentVendor)
            addEq(inboundShipments.vendorId, vendorId)
        }.uniqueResult()
    }

    fun singleOrNullByTokenAndBrand(
        session: ReadSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        brandToken: Token<BRAND>,
    ): DbFulfillmentInboundShipment? {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addEq(inboundShipments.token, inboundShipmentToken)
            addEq(inboundShipments.brandToken, brandToken)
            addIsNull(inboundShipments.deletedAt)
        }.uniqueResult()
    }

    fun singleOrNullByTokenAndBrandForUpdate(
        session: WriteSession,
        inboundShipmentToken: Token<FULFILLMENT_INBOUND_SHIPMENT>,
        brandToken: Token<BRAND>,
    ): DbFulfillmentInboundShipment? {
        return session.createYawnCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addEq(inboundShipments.token, inboundShipmentToken)
            addEq(inboundShipments.brandToken, brandToken)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE).uniqueResult()
    }

    fun findByBrandVendorAndStatuses(
        session: ReadSession,
        brandToken: Token<BRAND>,
        fulfillmentVendor: FulfillmentVendor,
        statuses: Collection<Status>,
        maxResults: Int,
    ): List<DbFulfillmentInboundShipment> {
        require(statuses.isNotEmpty()) { "statuses must not be empty" }
        require(maxResults > 0) { "maxResults must be positive but was $maxResults" }

        return session.createYawnCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addEq(inboundShipments.brandToken, brandToken)
            addEq(inboundShipments.fulfillmentVendor, fulfillmentVendor)
            addIn(inboundShipments.status, statuses)
            addIsNotNull(inboundShipments.vendorId)
            addIsNull(inboundShipments.deletedAt)
        }.maxResults(maxResults).list()
    }

    fun findByBrand(
        session: ReadSession,
        filter: FulfillmentInboundShipmentListFilter,
        sort: FulfillmentInboundShipmentListSort,
        page: Page,
    ): PaginationResult<DbFulfillmentInboundShipment> {
        if (filter.search != null && filter.search.vendorId == null && filter.search.inboundShipmentToken == null) {
            return PaginationResult.empty(page)
        }
        val direction = if (sort.descending) Direction.DESC else Direction.ASC
        return session.createYawnCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addListFilter(inboundShipments, filter)
        }.listPaginatedWithTotalResults(
            page = page,
            orders = listOf(
                { YawnQueryOrder(sortColumn(sort.column), direction, NullPrecedence.LAST) },
                { YawnQueryOrder(token, direction, NullPrecedence.NONE) },
            ),
            uniqueColumn = { token },
        )
    }

    fun existsForBrandByCreatedViaAndStatuses(
        session: ReadSession,
        brandToken: Token<BRAND>,
        createdVia: CreatedVia,
        statuses: Collection<Status>,
    ): Boolean {
        require(statuses.isNotEmpty()) { "statuses must not be empty" }

        return session.createYawnCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addEq(inboundShipments.brandToken, brandToken)
            addEq(inboundShipments.createdVia, createdVia)
            addIn(inboundShipments.status, statuses)
            addIsNull(inboundShipments.deletedAt)
        }.exists()
    }

    fun countByStatusForBrand(session: ReadSession, brandToken: Token<BRAND>): Map<Status, Long> {
        return session.createYawnProjectedCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addEq(inboundShipments.brandToken, brandToken)
            addIsNull(inboundShipments.deletedAt)
            project(
                YawnProjections.pair(
                    YawnProjections.groupBy(inboundShipments.status),
                    YawnProjections.rowCount(),
                ),
            )
        }.list().toMap()
    }

    /** Returns the count and the earliest and latest expected arrival dates of the brand's matching shipments. */
    fun findCountAndExpectedArrivalDateRangeForBrandByStatuses(
        session: ReadSession,
        brandToken: Token<BRAND>,
        statuses: Collection<Status>,
    ): Triple<Long, LocalDate?, LocalDate?> {
        require(statuses.isNotEmpty()) { "statuses must not be empty" }

        return session.createYawnProjectedCriteria(DbFulfillmentInboundShipmentTable) { inboundShipments ->
            addEq(inboundShipments.brandToken, brandToken)
            addIn(inboundShipments.status, statuses)
            addIsNull(inboundShipments.deletedAt)
            project(
                YawnProjections.triple(
                    YawnProjections.rowCount(),
                    YawnProjections.min(inboundShipments.expectedArrivalDate),
                    YawnProjections.max(inboundShipments.expectedArrivalDate),
                ),
            )
        }.list().single()
    }

    private fun EntityYawnQueryScope<
        DbFulfillmentInboundShipment,
        DbFulfillmentInboundShipmentTableDef<DbFulfillmentInboundShipment>,
        >.addListFilter(
        inboundShipments: DbFulfillmentInboundShipmentTableDef<DbFulfillmentInboundShipment>,
        filter: FulfillmentInboundShipmentListFilter,
    ) {
        addEq(inboundShipments.brandToken, filter.brandToken)
        addIsNull(inboundShipments.deletedAt)
        if (filter.statuses != null) {
            addIn(inboundShipments.status, filter.statuses)
        }
        if (filter.createdAtOrAfter != null) {
            addGe(inboundShipments.createdAt, filter.createdAtOrAfter)
        }
        if (filter.createdBefore != null) {
            addLt(inboundShipments.createdAt, filter.createdBefore)
        }
        if (filter.search != null) {
            addOrOfNotNull(
                filter.search.vendorId?.let { YawnRestrictions.eq(inboundShipments.vendorId, it) },
                filter.search.inboundShipmentToken?.let { YawnRestrictions.eq(inboundShipments.token, it) },
            )
        }
    }

    private fun DbFulfillmentInboundShipmentTableDef<DbFulfillmentInboundShipment>.sortColumn(
        column: FulfillmentInboundShipmentListSort.Column,
    ): YawnPathProvider<DbFulfillmentInboundShipment> = when (column) {
        FulfillmentInboundShipmentListSort.Column.CREATED_AT -> createdAt
        FulfillmentInboundShipmentListSort.Column.EXPECTED_ARRIVAL_DATE -> expectedArrivalDate
    }
}
