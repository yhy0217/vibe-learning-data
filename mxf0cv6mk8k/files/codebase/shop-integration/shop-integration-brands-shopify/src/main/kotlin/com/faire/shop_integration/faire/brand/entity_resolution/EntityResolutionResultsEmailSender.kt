package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.email.EmailRecipientData
import com.faire.email.EmailTemplate
import com.faire.email.OutgoingEmailSender
import com.faire.persistence.Transactor
import com.faire.retailers.internal_service.BrandShopifyEntityResolutionResultsReady
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_RESULTS_EMAIL_261119
import com.faire.shop_integration.faire.brand.BrandLinkDefaultUserTokenQueries
import com.faire.shop_integration.pos.shopify.ShopifyOAuthUrlBuilder
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val LINKING_TAB_PATH = "products"
private const val LINKING_TAB_STATE_QUERY_PARAMETER = "state"
private const val LINKING_TAB_STATE_UNLINKED = "unlinked"

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionResultsEmailSender @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val outgoingEmailSender: OutgoingEmailSender,
    private val shopifyOAuthUrlBuilder: ShopifyOAuthUrlBuilder,
) : EntityResolutionResultsNudge {
    override val nudgeName: String = "Results email"

    override fun send(results: EntityResolutionResults): EntityResolutionNudgeOutcome {
        if (!settings.get(results.brandToken, ENABLE_SHOPIFY_ENTITY_RESOLUTION_RESULTS_EMAIL_261119)) {
            return EntityResolutionNudgeOutcome.Skipped(
                "ENABLE_SHOPIFY_ENTITY_RESOLUTION_RESULTS_EMAIL_261119 is off for this brand.",
            )
        }
        if (results.pendingOptionCount == 0) {
            return EntityResolutionNudgeOutcome.Skipped("No pending links to review.")
        }
        val userToken = transactor.callPrimaryReadOnly { session ->
            BrandLinkDefaultUserTokenQueries.findDefaultUserToken(session, results.brandLinkId)?.userToken
        } ?: return EntityResolutionNudgeOutcome.Skipped("Brand link has no default user.")

        val template = EmailTemplate.BRAND_SHOPIFY_ENTITY_RESOLUTION_RESULTS_READY
        val linkingUrl = shopifyOAuthUrlBuilder.getShopifyAdminSalesChannelAppPageUrl(
            shopifyStoreId = results.shopifyStoreId,
            path = LINKING_TAB_PATH,
            queryParameters = mapOf(LINKING_TAB_STATE_QUERY_PARAMETER to LINKING_TAB_STATE_UNLINKED),
        )
        outgoingEmailSender.sendNow(
            template = template,
            toUser = userToken,
            data = BrandShopifyEntityResolutionResultsReady(
                brandToken = results.brandToken.id,
                requestToken = results.requestToken.id,
                linkedOptionCount = results.linkedOptionCount,
                pendingOptionCount = results.pendingOptionCount,
                importedOptionCount = results.importedOptionCount,
                shopifyStoreDomain = results.shopifyStoreId.shopUrl,
                linkingUrl = linkingUrl.toString(),
            ),
            idempotenceToken = "${results.requestToken.id}:$template",
            intendedRecipients = setOf(EmailRecipientData(userToken = userToken, type = EmailRecipientData.Type.TO)),
        )
        return EntityResolutionNudgeOutcome.Sent
    }
}
