package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.faire.brand.sync.out_of_stock_policy.FaireProductPushAllOutOfStockPoliciesJob
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState.LINKED
import com.faire.shop_integration.link.brand.DbBrandLinkTable
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import com.faire.shop_integration.PosLink.PosLinkState.LINKED as POS_LINKED

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
@NeverNotify
internal class ResyncOutOfStockPolicyBackfill @Inject constructor(
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
) : YawnParameterizedBackfill<DbBrandLink, ResyncOutOfStockPolicyBackfill.Params>() {

    data class Params(
        @Description("The brand token whose Shopify out-of-stock policies should be re-synced.")
        val brandToken: String,
    )

    override fun backfill(session: WriteSession, entity: DbBrandLink, config: BackfillConfig<Params>) {
        if (!settings.get(entity.faire_brand.token, ENABLE_SHOPIFY_INVENTORY_POLICY_SYNC_260918)) {
            return
        }

        if (config.dryRun) {
            return
        }

        jobPublisher.publish(FaireProductPushAllOutOfStockPoliciesJob(brandLinkToken = entity.token))
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbBrandLink, *> {
        return session.createYawnCriteria(DbBrandLinkTable) { brandLinks ->
            val faireBrands = join(brandLinks.faire_brand)
            val posLinks = join(brandLinks.pos_link)
            addEq(faireBrands.token, config.parameters.brandToken.toToken<BRAND>())
            addEq(brandLinks.linkState, LINKED)
            addEq(posLinks.linkState, POS_LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, SHOPIFY_SALES_CHANNEL_BRAND)
            addEq(brandLinks.outOfStockPolicySync, true)
        }
    }
}
