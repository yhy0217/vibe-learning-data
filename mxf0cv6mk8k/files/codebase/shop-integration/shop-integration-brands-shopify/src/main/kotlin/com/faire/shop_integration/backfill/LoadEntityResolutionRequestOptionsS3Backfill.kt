package com.faire.shop_integration.backfill

import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST_OPTION
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.getByToken
import com.faire.shop_integration.backfill.EntityResolutionRequestOptionsCsvParser.RequestOptionRow
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequest
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequestOption
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequestOptionTable
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
@NotifyAfter("2026-12-31")
internal class LoadEntityResolutionRequestOptionsS3Backfill @Inject constructor(
    transactor: Transactor,
    private val requestOptionFactory: DbBrandEntityResolutionRequestOption.Factory,
) : EntityResolutionS3CsvBackfill<RequestOptionRow, DbBrandEntityResolutionRequest>(
    transactor = transactor,
    parseColumns = EntityResolutionRequestOptionsCsvParser::parseColumns,
) {

    override fun findParent(session: ReadSession, row: RequestOptionRow): DbBrandEntityResolutionRequest? {
        val details = mapOf(
            "optionToken" to row.token.id,
            "requestToken" to row.requestToken.id,
            "shopifyVariantId" to row.shopifyVariantId.toString(),
        )
        if (optionExists(session, row)) return skip("option already exists", details)
        return session.getByToken<DbBrandEntityResolutionRequest, BRAND_ENTITY_RESOLUTION_REQUEST>(row.requestToken)
            ?: skip("request not found", details, warn = true)
    }

    override fun insert(session: WriteSession, row: RequestOptionRow, parent: DbBrandEntityResolutionRequest) {
        requestOptionFactory.create(
            session = session,
            dbRequest = parent,
            shopifyVariantId = row.shopifyVariantId,
            token = row.token,
        )
    }

    private fun optionExists(session: ReadSession, row: RequestOptionRow): Boolean {
        val tokenExists = session.getByToken<
            DbBrandEntityResolutionRequestOption,
            BRAND_ENTITY_RESOLUTION_REQUEST_OPTION,
            >(row.token) != null
        return tokenExists || session.createYawnCriteria(DbBrandEntityResolutionRequestOptionTable) { options ->
            addEq(options.requestToken, row.requestToken)
            addEq(options.shopifyVariantId, row.shopifyVariantId)
        }.uniqueResult() != null
    }
}
