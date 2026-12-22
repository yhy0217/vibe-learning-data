package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.castAs
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.PosLink.PosLinkState
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjections

internal object BrandOrderFulfillmentSyncStatusQueries : EntityQueries<DbBrandOrderFulfillmentSyncStatus>(
    DbBrandOrderFulfillmentSyncStatus::class.java,
) {
    fun enablementRetagCriteria(
        session: ReadSession,
        brandToken: String?,
    ): EntityYawnQueryBuilder<DbBrandOrderFulfillmentSyncStatus, *> {
        return session.createYawnCriteria(DbBrandOrderFulfillmentSyncStatusTable) { statuses ->
            addIn(statuses.fulfillmentSyncStatus, setOf(FulfillmentSyncStatus.SKIPPED, FulfillmentSyncStatus.ERRORED))
            val linkedShopifyOrders = createProjectedSubQuery(DbFaireBrandOrderMatchTable.forSubQuery()) { matches ->
                val brandLinks = join(matches.brand_link)
                val posLinks = join(brandLinks.pos_link)
                addEq(posLinks.posSource, PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND)
                addEq(posLinks.linkState, PosLinkState.LINKED)
                if (brandToken != null) {
                    val brands = join(brandLinks.faire_brand)
                    addEq(brands.token, brandToken.toToken<BRAND>())
                }
                project(YawnProjections.mapping(matches.id) { it.castAs<DbBrandOrderFulfillmentSyncStatus>() })
            }
            addIn(statuses.id, linkedShopifyOrders)
        }
    }

    fun singleOrNullByBrandOrderMatchId(
        session: ReadSession,
        brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
    ): DbBrandOrderFulfillmentSyncStatus? {
        return findByIdOrNull(session, brandOrderMatchId.castAs<DbBrandOrderFulfillmentSyncStatus>())
    }
}
