package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler.SkipJobException
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.load
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Single source of truth for the conditions a Shopify product must meet before it is auto-created on Faire.
 *
 * [CreateFaireBrandProductJobHandler] enforces these right before creating the product. They live here, split into
 * brand-link-level and product-level entry points, so the code that publishes those jobs can run the same
 * checks up front and avoid enqueuing jobs that the handler would only skip.
 *
 * Checks other than [validateBrandLink] return a plain answer instead of throwing, because the publisher is not a job
 * and has no skip outcome; each caller decides how to react. Entry points take ids and load through the session, which
 * returns the entity the caller already loaded in that session.
 */
@Singleton
internal class ProductAutoCreationPreconditionValidator @Inject constructor(
    private val productAutoCreationAndStatusSyncReleaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
) {
    /**
     * Ensures the brand link is an active, fully onboarded Shopify sales channel link with product auto-creation
     * released, and returns it so callers don't load it twice. Throws [SkipJobException] like the shared brand link
     * validation it builds on.
     */
    fun validateBrandLink(session: ReadSession, brandLinkToken: Token<RETAILER_POS_BRAND_LINK>): DbBrandLink {
        val dbBrandLink = ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(
            session = session,
            brandLinkToken = brandLinkToken,
        )
        if (!productAutoCreationAndStatusSyncReleaseHelper.isReleasedForBrandLink(session, dbBrandLink)) {
            throw SkipJobException("Product auto creation is not released for brand")
        }
        return dbBrandLink
    }

    fun hasFinishedIntegrationOnboarding(session: ReadSession, brandLinkId: Id<DbBrandLink>): Boolean {
        return ShopifySyncJobValidationHelper.hasFinishedIntegrationOnboarding(
            session.load(brandLinkId).integrationOnboardingStage,
        )
    }

    /**
     * Without an import lifecycle state there is no way to tell whether to create the product as published or draft.
     * Kept apart from [validateBrandLink] because the handler checks it after [isPosProductDeleted], and the first
     * failing check decides the reported skip reason.
     */
    fun isImportToFaireConfigured(session: ReadSession, brandLinkId: Id<DbBrandLink>): Boolean {
        return session.load(brandLinkId).importProductsToFaireAs != null
    }

    /**
     * A deleted POS product is one that is no longer published on Shopify, so there is nothing to create on Faire.
     */
    fun isPosProductDeleted(session: ReadSession, posProductId: Id<DbPosProduct>): Boolean {
        return session.load(posProductId).deleted
    }

    /**
     * A POS product with any option matched to a Faire product has already been created on Faire. Returns the
     * matched Faire products rather than a yes/no answer, because the handler treats a match to a product that was
     * just soft-deleted on Faire as "retry later" instead of "skip".
     */
    fun findMatchedFaireProductTokens(session: ReadSession, posProductId: Id<DbPosProduct>): Set<Token<PRODUCT>> {
        return BrandProductOptionMatchQueries.getDistinctProductIdsByPosLinkTokenAndPosProductId(
            session = session,
            posLinkToken = session.load(posProductId).pos_link.token,
            posProductId = posProductId,
        )
    }
}
