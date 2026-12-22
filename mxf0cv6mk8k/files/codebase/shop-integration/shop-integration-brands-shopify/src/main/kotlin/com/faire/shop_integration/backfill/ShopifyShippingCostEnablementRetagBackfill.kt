package com.faire.shop_integration.backfill

import com.faire.backfila.client.BackfillConfig
import com.faire.backfila.client.BaseBackfillConfig
import com.faire.core.common.NotifyAfter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.castAs
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.persistence.load
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.faire.brand.order_match.BrandOrderFulfillmentSyncStatusQueries
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.sync.brandorder.BrandOrderShippingCostRetagService
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_FULFILLMENT_SYNC)
@NotifyAfter("2027-01-15")
internal class ShopifyShippingCostEnablementRetagBackfill @Inject constructor(
    private val settings: Settings,
    private val retagService: BrandOrderShippingCostRetagService,
) : YawnParameterizedBackfill<DbBrandOrderFulfillmentSyncStatus, ShopifyShippingCostEnablementRetagBackfill.Params>() {
    data class Params(val brandToken: String? = null)

    override fun primaryKeyName(config: BaseBackfillConfig<Params>): String = "brand_order_match_id"

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbBrandOrderFulfillmentSyncStatus, *> {
        return BrandOrderFulfillmentSyncStatusQueries.enablementRetagCriteria(session, config.parameters.brandToken)
    }

    override fun backfill(
        session: WriteSession,
        entity: DbBrandOrderFulfillmentSyncStatus,
        config: BackfillConfig<Params>,
    ) {
        val dbMatch = session.load(entity.id.castAs<DbFaireBrandOrderMatch>())
        if (!settings.get(dbMatch.brand_link.faire_brand.token, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014)) {
            return
        }
        val action = retagService.action(session, dbMatch, entity) ?: return
        if (config.dryRun) {
            logger.info(
                message = if (action == BrandOrderShippingCostRetagService.Action.REMOVE_SYNC_FAILED_TAG) {
                    "Enablement retag dry run would remove Sync Failed if present"
                } else {
                    "Enablement retag dry run would mark Shipping Cost Needed"
                },
                metadata = CustomLogDetails.metadata(
                    "brandToken" to dbMatch.brand_link.faire_brand.token.id,
                    "brandOrderToken" to dbMatch.brand_order.token.id,
                    "shopifyOrderId" to dbMatch.pos_order?.external_id.orEmpty(),
                    "action" to action.name,
                ),
            )
            return
        }
        retagService.apply(session, dbMatch, entity, action)
    }
}
