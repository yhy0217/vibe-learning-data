package com.faire.shop_integration.backfill

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductTableDefType
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffix
import com.faire.shop_integration.syncpos.shopify.product.DbShopifyPosProductTemplateSuffixTable
import com.faire.yawn.criteria.builder.DetachedYawnBuilder
import com.faire.yawn.criteria.query.BaseYawnQueryScope

internal object ShopifyTemplateSuffixBackfillQueries {
    fun findBackfillProductsPageForPosLink(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        afterProductExternalId: String?,
        maxResults: Int,
    ): List<TemplateSuffixBackfillProduct> {
        return session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
            val posLinks = join(posProducts.pos_link)
            addEq(posProducts.pos_link_id, posLinkId)
            if (afterProductExternalId != null) {
                addGt(posProducts.external_id, afterProductExternalId)
            }
            addNotExists(storedTemplateSuffixSubquery(scope = this, posProducts = posProducts))
            orderAsc(posProducts.external_id)
            project(
                TemplateSuffixBackfillProductProjection.create(
                    posProductId = posProducts.id,
                    productExternalId = posProducts.external_id,
                    posLinkId = posProducts.pos_link.foreignKey,
                    posLinkToken = posLinks.token,
                ),
            )
        }.maxResults(maxResults).list()
    }

    fun findBackfillProducts(
        session: ReadSession,
        posProductIds: Collection<Id<DbPosProduct>>,
    ): List<TemplateSuffixBackfillProduct> {
        return session.createYawnProjectedCriteria(DbPosProductTable) { posProducts ->
            val posLinks = join(posProducts.pos_link)
            addIn(posProducts.id, posProductIds)
            project(
                TemplateSuffixBackfillProductProjection.create(
                    posProductId = posProducts.id,
                    productExternalId = posProducts.external_id,
                    posLinkId = posProducts.pos_link.foreignKey,
                    posLinkToken = posLinks.token,
                ),
            )
        }.list()
    }

    fun storedTemplateSuffixSubquery(
        scope: BaseYawnQueryScope<DbPosProduct, DbPosProduct, DbPosProductTableDefType>,
        posProducts: DbPosProductTableDefType,
    ): DetachedYawnBuilder<DbPosProduct, DbShopifyPosProductTemplateSuffix, *> {
        return scope.createSubQuery(DbShopifyPosProductTemplateSuffixTable.forSubQuery()) { templateSuffixes ->
            addEq(templateSuffixes.posProductId, posProducts.id)
        }
    }
}
