package com.faire.shop_integration.shopify_sales_channel

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_INBOUND_APPLICATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.shop_integration.BrandInboundApplicationInfo
import com.faire.shop_integration.BrandInboundApplicationStatus
import com.faire.shop_integration.BrandsServiceClient
import com.faire.shop_integration.ShopifySalesChannelAppInstallationStatus
import com.faire.shop_integration.link.brand.BrandInboundApplicationLinkQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Resolves the Shopify Sales Channel app installation state and brand inbound application
 * status for a given Shopify store.
 *
 * Installation state is determined by the POS link chain: whether the store has a POS link
 * at all, and whether that link is associated with a Faire brand. Inbound application info
 * is only fetched when the store is linked to Shopify but not yet linked to a Faire brand
 * (i.e. the brand is still going through the inbound application flow).
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class ShopifySalesChannelService @Inject internal constructor(
    private val transactor: Transactor,
    private val brandsServiceClient: BrandsServiceClient,
) {
    /** Returns installation status and inbound application info together for the app summary endpoint. */
    fun getAppSummary(shopifyStoreId: ShopifyStoreId): AppSummary {
        val (appInstallationStatus, brandInboundApplicationToken) =
            getBrandAppInstallationStatusAndInboundApplicationToken(shopifyStoreId)
        return AppSummary(
            appInstallationStatus = appInstallationStatus,
            brandInboundApplicationInfo = getInboundApplicationInfo(appInstallationStatus, brandInboundApplicationToken),
        )
    }

    /** Returns inbound application info, or null if the store is not in the inbound application flow. */
    fun getBrandInboundApplicationInfo(shopifyStoreId: ShopifyStoreId): BrandInboundApplicationInfo? {
        val (appInstallationStatus, brandInboundApplicationToken) =
            getBrandAppInstallationStatusAndInboundApplicationToken(shopifyStoreId)
        return getInboundApplicationInfo(appInstallationStatus, brandInboundApplicationToken)
    }

    /**
     * Resolves inbound application info based on installation status:
     * - Not linked without a Faire brand -> null (not in the inbound application flow)
     * - Linked without a Faire brand but no application token -> APPLICATION_UNLINKED
     * - Linked with an application token -> fetches status from the brands service
     */
    private fun getInboundApplicationInfo(
        appInstallationStatus: ShopifySalesChannelAppInstallationStatus,
        brandInboundApplicationToken: Token<BRAND_INBOUND_APPLICATION>?,
    ): BrandInboundApplicationInfo? {
        if (appInstallationStatus != ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND) {
            return null
        }
        if (brandInboundApplicationToken == null) {
            return BrandInboundApplicationInfo(
                brandInboundApplicationStatus = BrandInboundApplicationStatus.APPLICATION_UNLINKED,
            )
        }
        return brandsServiceClient.getBrandInboundApplicationInfo(brandInboundApplicationToken)
    }

    /**
     * Determines the Shopify Sales Channel app installation status and, when the store is
     * linked to Shopify but not yet to a Faire brand, looks up the associated inbound
     * application token.
     */
    fun getBrandAppInstallationStatusAndInboundApplicationToken(shopifyStoreId: ShopifyStoreId):
        Pair<ShopifySalesChannelAppInstallationStatus, Token<BRAND_INBOUND_APPLICATION>?> {
        return transactor.callPrimaryReadOnly { session ->
            val dbPosLink = ShopifySalesChannelPosLinkResolver.resolvePosLink(session, shopifyStoreId)
            val appInstallationStatus = when {
                dbPosLink == null -> ShopifySalesChannelAppInstallationStatus.SHOPIFY_UNLINKED
                BrandLinkQueries.activeExistsByPosLinkId(
                    session,
                    dbPosLink.id,
                ) -> ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITH_FAIRE_BRAND
                else -> ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND
            }

            val brandInboundApplicationToken =
                if (appInstallationStatus == ShopifySalesChannelAppInstallationStatus.SHOPIFY_LINKED_WITHOUT_FAIRE_BRAND) {
                    findLinkedApplicationToken(session, shopifyStoreId, dbPosLink!!)
                } else {
                    null
                }

            return@callPrimaryReadOnly Pair(appInstallationStatus, brandInboundApplicationToken)
        }
    }

    /**
     * The link is created against whichever pos link existed at signup and is never migrated, so on
     * a store whose pointer has diverged it can sit on either row. Checking only the resolved row
     * would report a still-linked application as [BrandInboundApplicationStatus.APPLICATION_UNLINKED].
     */
    private fun findLinkedApplicationToken(
        session: ReadSession,
        shopifyStoreId: ShopifyStoreId,
        dbResolvedPosLink: DbPosLink,
    ): Token<BRAND_INBOUND_APPLICATION>? {
        val posLinkTokens = setOfNotNull(
            dbResolvedPosLink.token,
            ShopifySalesChannelPosLinkResolver.findPointerPosLink(session, shopifyStoreId)?.token,
        )
        return posLinkTokens.firstNotNullOfOrNull {
            BrandInboundApplicationLinkQueries.findLinkedApplicationByPosLinkToken(session = session, posLinkToken = it)
        }?.brandInboundApplicationToken
    }

    data class AppSummary(
        val appInstallationStatus: ShopifySalesChannelAppInstallationStatus,
        val brandInboundApplicationInfo: BrandInboundApplicationInfo?,
    )
}
