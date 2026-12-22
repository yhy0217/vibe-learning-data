package com.faire.shop_integration.backfill

import app.cash.backfila.client.Description
import com.faire.backfila.client.BackfillConfig
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.common.toToken
import com.faire.core.common.NeverNotify
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.entity_backfill.YawnParameterizedBackfill
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.PosLink.PosLinkState.LINKED
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosLinkTable
import com.faire.shop_integration.syncpos.common.persistence.PosLinkQueries
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifyPullAllSellingPlanGroupsJob
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

/**
 * Pulls the Shopify selling plan groups of linked Sales Channel brands with selling plan sync turned on. Brands
 * linked before selling plan replication was rolled out to them never had their groups pulled, and product pulls
 * only fetch selling plans for new products and variants.
 */
@Singleton
@TagProductArea(ProductArea.PREORDERS)
@NeverNotify
internal class ShopifySellingPlanGroupsBackfill @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
) : YawnParameterizedBackfill<DbPosLink, ShopifySellingPlanGroupsBackfill.Params>() {
    data class Params(
        @Description("Comma-separated POS link tokens. Restricts the run to those links; empty means every link.")
        val posLinkTokens: String = "",
    ) {
        fun posLinkTokenList(): List<Token<RETAILER_POS_LINK>> {
            return posLinkTokens.split(",").mapNotNull { token ->
                token.trim().takeIf { trimmedToken -> trimmedToken.isNotEmpty() }?.toToken<RETAILER_POS_LINK>()
            }
        }
    }

    override fun criteria(
        session: ReadSession,
        config: BackfillConfig<Params>,
    ): EntityYawnQueryBuilder<DbPosLink, *> {
        val posLinkTokens = config.parameters.posLinkTokenList()
        require(config.parameters.posLinkTokens.isEmpty() || posLinkTokens.isNotEmpty()) {
            "posLinkTokens must list at least one token, or be empty to run for every link"
        }

        return session.createYawnCriteria(DbPosLinkTable) { posLinks ->
            addEq(posLinks.linkState, LINKED)
            addEq(posLinks.posType, SHOPIFY)
            addEq(posLinks.posSource, SHOPIFY_SALES_CHANNEL_BRAND)
            if (posLinkTokens.isNotEmpty()) {
                addIn(posLinks.token, posLinkTokens)
            }
        }
    }

    override fun runBatch(keys: List<Id<DbPosLink>>, config: BackfillConfig<Params>) {
        val eligiblePosLinkIds = keys.filter { posLinkId ->
            productPullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(posLinkId)
        }
        if (eligiblePosLinkIds.isEmpty()) {
            return
        }
        val eligiblePosLinkTokens = transactor.callPrimaryReadOnly { session ->
            PosLinkQueries.findTokensByIds(session = session, posLinkIds = eligiblePosLinkIds)
        }
        for (posLinkToken in eligiblePosLinkTokens) {
            if (config.dryRun) {
                logger.info(
                    message = "Selling plan groups backfill dry run would pull all selling plan groups",
                    metadata = CustomLogDetails.metadata("posLinkToken" to posLinkToken),
                )
                continue
            }
            jobPublisher.publish(ShopifyPullAllSellingPlanGroupsJob(posLinkToken = posLinkToken))
        }
    }
}
