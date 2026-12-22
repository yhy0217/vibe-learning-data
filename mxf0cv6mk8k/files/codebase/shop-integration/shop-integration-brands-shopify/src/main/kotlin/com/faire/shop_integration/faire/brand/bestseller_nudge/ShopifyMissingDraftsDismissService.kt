package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.api.ApiException.Companion.badRequest
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.proto.products.DeleteProductRequest
import com.faire.shop_integration.DismissShopifyMissingDraftResponse
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_UNKNOWN
import com.faire.shop_integration.faire.brand.bestseller_nudge.BestsellerNudgeDismissalActionType.DELETE
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.exception.ConstraintViolationException

@Singleton
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class ShopifyMissingDraftsDismissService @Inject internal constructor(
    private val transactor: Transactor,
    private val catalogsServiceClient: CatalogsServiceClient,
    private val clock: Clock,
) {
    fun dismiss(
        brandToken: Token<BRAND>,
        brandLinkId: Id<DbBrandLink>,
        faireProductToken: Token<PRODUCT>,
        actionType: ShopifyMissingDraftDismissActionType,
    ): DismissShopifyMissingDraftResponse {
        if (actionType == SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_UNKNOWN) {
            throw badRequest("actionType must be KEEP or DELETE")
        }

        val existingActionType = transactor.callPrimaryReadOnly { session ->
            BestsellerNudgeMissingDraftDismissalQueries
                .singleOrNullByBrandAndProductToken(session, brandToken, faireProductToken)
                ?.actionType
        }

        if (existingActionType == DELETE) {
            return DismissShopifyMissingDraftResponse()
        }

        val isRepeatKeepDismissal =
            actionType == SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP && existingActionType != null
        if (isRepeatKeepDismissal) {
            upsertDismissal(brandToken, faireProductToken, actionType)
            return DismissShopifyMissingDraftResponse()
        }

        val isMissingDraftCandidate = transactor.callPrimaryReadOnly { session ->
            BrandProductOptionMatchQueries
                .isMatchedDraftProductForMissingDraftsNudge(session, brandLinkId, faireProductToken)
        }
        if (!isMissingDraftCandidate) {
            throw badRequest("Product $faireProductToken is not an eligible missing-draft for this brand")
        }

        if (actionType == SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE) {
            catalogsServiceClient.deleteProduct(
                DeleteProductRequest(
                    productToken = faireProductToken.id,
                    changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE.toProto(),
                ),
            )
        }

        upsertDismissal(brandToken, faireProductToken, actionType)

        return DismissShopifyMissingDraftResponse()
    }

    private fun upsertDismissal(
        brandToken: Token<BRAND>,
        faireProductToken: Token<PRODUCT>,
        actionType: ShopifyMissingDraftDismissActionType,
    ) {
        val dismissedAt = clock.currentDateTime()
        try {
            transactor.callPrimary { session ->
                val dbExisting = BestsellerNudgeMissingDraftDismissalQueries
                    .singleOrNullByBrandAndProductToken(session, brandToken, faireProductToken)
                if (dbExisting == null) {
                    DbBestsellerNudgeMissingDraftDismissal.Factory.create(
                        session = session,
                        brandToken = brandToken,
                        faireProductToken = faireProductToken,
                        actionType = actionType,
                        dismissedAt = dismissedAt,
                    )
                } else {
                    dbExisting.recordDismissal(actionType = actionType, dismissedAt = dismissedAt)
                    session.update(dbExisting)
                }
            }
        } catch (_: ConstraintViolationException) {
        }
    }
}
