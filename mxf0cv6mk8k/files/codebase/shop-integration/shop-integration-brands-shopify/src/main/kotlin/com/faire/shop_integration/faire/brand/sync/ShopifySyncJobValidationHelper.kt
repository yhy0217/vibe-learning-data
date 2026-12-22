package com.faire.shop_integration.faire.brand.sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.proto.data.PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage
import com.faire.shop_integration.BrandLinkSummary.IntegrationOnboardingStage.PREFERENCES_SAVED
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct

@TagProductArea(ProductArea.BRAND_INTEGRATIONS)
internal object ShopifySyncJobValidationHelper {
    fun validateBrandLinkFromBrandLinkToken(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ): DbBrandLink {
        val dbBrandLink = BrandLinkQueries.findByToken(session, brandLinkToken)

        if (!dbBrandLink.isActive()) {
            throw SkipJobException("Brand link $brandLinkToken is not active")
        }

        validateBrandLink(session, dbBrandLink)
        return dbBrandLink
    }

    fun validateBrandLinkFromPosLinkToken(session: ReadSession, posLinkToken: Token<RETAILER_POS_LINK>): DbBrandLink {
        val dbBrandLink = BrandLinkQueries.findActiveByPosLinkToken(session, posLinkToken)
            ?: throw SkipJobException("No active brand link found for posLinkToken $posLinkToken.")

        validateBrandLink(session, dbBrandLink)
        return dbBrandLink
    }

    fun hasFinishedIntegrationOnboarding(stage: IntegrationOnboardingStage): Boolean {
        return stage == PREFERENCES_SAVED
    }

    private fun validateBrandLink(session: ReadSession, dbBrandLink: DbBrandLink) {
        if (!hasFinishedIntegrationOnboarding(dbBrandLink.integrationOnboardingStage)) {
            throw SkipJobException("Brand hasn't finished integration onboarding flow yet.")
        }

        if (dbBrandLink.pos_link.posSource != SHOPIFY_SALES_CHANNEL_BRAND) {
            throw SkipJobException("Not a SHOPIFY_SALES_CHANNEL_BRAND pos link")
        }
    }

    fun validateShopifyProductIsMatchedToExactlyOneNonDeletedFaireProduct(
        session: ReadSession,
        posProductId: Id<DbPosProduct>,
        posLinkToken: Token<RETAILER_POS_LINK>,
    ): Token<PRODUCT> {
        val matchedFaireBrandProductTokens =
            BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
                session = session,
                posLinkToken = posLinkToken,
                posProductId = posProductId,
            )

        if (matchedFaireBrandProductTokens.size > 1) {
            throw SkipJobException(
                "Cross match: POS product [posLinkToken=$posLinkToken, posProductId=$posProductId] has variant " +
                    "options matched to multiple Faire products, so we don't know which one to sync: " +
                    "$matchedFaireBrandProductTokens. Match every variant option of this POS product to the same " +
                    "single Faire product to resolve.",
            )
        }

        if (matchedFaireBrandProductTokens.isEmpty()) {
            throw SkipJobException("PosLink [$posLinkToken] with posProductId [$posProductId] has no matches")
        }

        return matchedFaireBrandProductTokens.single()
    }

    fun validateFaireProductIsMatchedToExactlyOnePosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireProductToken: Token<PRODUCT>,
        posProductId: Id<DbPosProduct>,
    ) {
        val matchedPosProductIds = BrandProductOptionMatchQueries.getMatchedPosProductIdsForFaireProductToken(
            session = session,
            brandLinkId = brandLinkId,
            faireProductToken = faireProductToken,
        )

        if (matchedPosProductIds.size > 1) {
            throw SkipJobException(
                "Cross match: Faire product [$faireProductToken] has variant options matched to multiple POS " +
                    "products, so we don't know which one to sync: $matchedPosProductIds. Match every variant " +
                    "option of this Faire product to the same single POS product to resolve.",
            )
        }

        if (matchedPosProductIds.isEmpty()) {
            throw SkipJobException("Faire product [$faireProductToken] has no POS product matches")
        }

        if (matchedPosProductIds.single() != posProductId) {
            throw SkipJobException(
                "Faire product [$faireProductToken] is matched to a different POS product: ${matchedPosProductIds.single()}",
            )
        }
    }
}
