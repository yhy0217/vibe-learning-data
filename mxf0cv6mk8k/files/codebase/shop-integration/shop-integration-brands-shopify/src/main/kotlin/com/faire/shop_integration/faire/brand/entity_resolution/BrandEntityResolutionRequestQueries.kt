package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.link.brand.DbBrandLink

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object BrandEntityResolutionRequestQueries {
    fun singleOrNullByRunId(
        session: ReadSession,
        runId: String,
    ): DbBrandEntityResolutionRequest? {
        return session.createYawnCriteria(DbBrandEntityResolutionRequestTable) { requests ->
            addEq(requests.runId, runId)
        }.uniqueResult()
    }

    fun existsByBrandLinkId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): Boolean {
        return session.createYawnCriteria(DbBrandEntityResolutionRequestTable) { requests ->
            addEq(requests.brandLink, brandLinkId)
        }.exists()
    }
}
