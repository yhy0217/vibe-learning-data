package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.link.brand.DbBrandLink

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object BrandEntityResolutionPendingLinkQueries {
    fun findByFaireProductOptionTokens(
        session: ReadSession,
        faireProductOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbBrandEntityResolutionPendingLink> {
        if (faireProductOptionTokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbBrandEntityResolutionPendingLinkTable) { pendingLinks ->
            addIn(pendingLinks.faireProductOptionToken, faireProductOptionTokens)
        }
            .maxResults(faireProductOptionTokens.size)
            .list()
    }

    fun findByBrandLinkAndFaireProductOptionTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireProductOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbBrandEntityResolutionPendingLink> {
        if (faireProductOptionTokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbBrandEntityResolutionPendingLinkTable) { pendingLinks ->
            addEq(pendingLinks.brandLink, brandLinkId)
            addIn(pendingLinks.faireProductOptionToken, faireProductOptionTokens)
        }
            .maxResults(faireProductOptionTokens.size)
            .list()
    }

    fun findPendingByBrandLinkAndShopifyVariantIds(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        shopifyVariantIds: Collection<Long>,
    ): List<DbBrandEntityResolutionPendingLink> {
        if (shopifyVariantIds.isEmpty()) return listOf()

        return session.createYawnCriteria(DbBrandEntityResolutionPendingLinkTable) { pendingLinks ->
            addEq(pendingLinks.brandLink, brandLinkId)
            addIn(pendingLinks.shopifyVariantId, shopifyVariantIds)
            addEq(pendingLinks.status, BrandEntityResolutionPendingLinkStatus.PENDING)
        }.list()
    }

    fun findPendingShopifyVariantIds(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        shopifyVariantIds: Collection<Long>,
    ): Set<Long> {
        if (shopifyVariantIds.isEmpty()) return setOf()

        return session.createYawnProjectedCriteria(DbBrandEntityResolutionPendingLinkTable) { pendingLinks ->
            addEq(pendingLinks.brandLink, brandLinkId)
            addIn(pendingLinks.shopifyVariantId, shopifyVariantIds)
            addEq(pendingLinks.status, BrandEntityResolutionPendingLinkStatus.PENDING)
            project(pendingLinks.shopifyVariantId)
        }.set()
    }
}
