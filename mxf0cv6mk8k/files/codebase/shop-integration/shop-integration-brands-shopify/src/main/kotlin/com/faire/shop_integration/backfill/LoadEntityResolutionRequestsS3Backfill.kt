package com.faire.shop_integration.backfill

import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.getByToken
import com.faire.shop_integration.backfill.EntityResolutionRequestsCsvParser.RequestRow
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequest
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequestState
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
@NotifyAfter("2026-12-31")
internal class LoadEntityResolutionRequestsS3Backfill @Inject constructor(
    transactor: Transactor,
    private val requestFactory: DbBrandEntityResolutionRequest.Factory,
    private val requestStateFactory: DbBrandEntityResolutionRequestState.Factory,
) : EntityResolutionS3CsvBackfill<RequestRow, DbBrandLink>(
    transactor = transactor,
    parseColumns = EntityResolutionRequestsCsvParser::parseColumns,
) {

    override fun findParent(session: ReadSession, row: RequestRow): DbBrandLink? {
        val details = mapOf("requestToken" to row.token.id, "brandLinkToken" to row.brandLinkToken.id)
        if (session.getByToken<DbBrandEntityResolutionRequest, BRAND_ENTITY_RESOLUTION_REQUEST>(row.token) != null) {
            return skip("request already exists", details)
        }
        return BrandLinkQueries.findByTokenOrNull(session, row.brandLinkToken)
            ?: skip("brand link not found", details, warn = true)
    }

    override fun insert(session: WriteSession, row: RequestRow, parent: DbBrandLink) {
        val dbRequest = requestFactory.create(
            session = session,
            dbBrandLink = parent,
            scheduledAt = row.scheduledAt,
            shopifyOptionCount = row.shopifyOptionCount,
            faireOptionCount = row.faireOptionCount,
            token = row.token,
        )
        requestStateFactory.create(session, dbRequest)
    }
}
