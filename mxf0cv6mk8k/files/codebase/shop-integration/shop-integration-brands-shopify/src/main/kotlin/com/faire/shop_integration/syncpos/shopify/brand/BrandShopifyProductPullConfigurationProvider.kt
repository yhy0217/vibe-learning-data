package com.faire.shop_integration.syncpos.shopify.brand

import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_TEMPLATE_SUFFIX_SYNC_261202
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_VARIANT_PRICE_FOR_SHOP_CURRENCY_260921
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCTS_REQUEST_LIMIT
import com.faire.settings.ShopIntegrationSetting.SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS
import com.faire.shop_integration.faire.brand.FaireSalesChannelPublicationProvider
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.BrandLinkState
import com.faire.shop_integration.link.brand.preorder_sync.BrandLinkPreorderSyncSettingQueries
import com.faire.shop_integration.link.brand.preorder_sync.PreorderProductSyncMode
import com.faire.shop_integration.link.brand.preorder_sync.PreorderSignalSource
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullConfiguration
import com.faire.shop_integration.syncpos.shopify.ShopifyProductPullConfigurationProvider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandShopifyProductPullConfigurationProvider @Inject constructor(
    private val faireSalesChannelPublicationProvider: FaireSalesChannelPublicationProvider,
    private val posLinkScoping: PosLinkScoping,
    private val settings: Settings,
    private val transactor: Transactor,
) : ShopifyProductPullConfigurationProvider {
    override fun getPullConfiguration(): ShopifyProductPullConfiguration {
        return ShopifyProductPullConfiguration(
            numProductsToRequest = settings.get(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCTS_REQUEST_LIMIT),
            numVariantsToRequest = settings.get(SHOPIFY_GRAPHQL_BRAND_GET_PRODUCT_MAX_SUPPORTED_VARIANTS),
            requestPublishedOnPublication = true,
            publicationId = getSalesChannelPublicationId(),
            requestPrices = true,
        )
    }

    override fun useCompareAtPriceIfMeetsCriteria(posLinkId: Id<DbPosLink>): Boolean {
        val (brandToken, isRetailPriceSourceOfTruthForBrand) = transactor.callPrimaryReadOnly { session ->
            val brandTokenAndPriceConversionSettings =
                BrandLinkQueries.getActiveBrandTokenAndPriceConversionSettingsByPosLinkId(session, posLinkId)
            Pair(
                brandTokenAndPriceConversionSettings?.brandToken,
                brandTokenAndPriceConversionSettings?.dbPriceConversionSetting?.isRetailPriceSourceOfTruth(),
            )
        }

        return !(brandToken == null || isRetailPriceSourceOfTruthForBrand != true)
    }

    override fun useVariantPriceForShopCurrency(posLinkId: Id<DbPosLink>): Boolean {
        val brandToken = transactor.callPrimaryReadOnly { session ->
            BrandLinkQueries.getActiveBrandTokenAndPriceConversionSettingsByPosLinkId(session, posLinkId)?.brandToken
        }
        return brandToken != null && settings.get(brandToken, ENABLE_SHOPIFY_VARIANT_PRICE_FOR_SHOP_CURRENCY_260921)
    }

    override fun isPreorderSyncWithSellingPlansSelected(posLinkId: Id<DbPosLink>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = findActiveBrandLinkWithSellingPlanSyncEnabled(session, posLinkId)
                ?: return@callPrimaryReadOnly false
            val dbPreorderSyncSetting = BrandLinkPreorderSyncSettingQueries
                .singleOrNullByBrandLinkId(session, dbBrandLink.id)
                ?: return@callPrimaryReadOnly false
            dbPreorderSyncSetting.preorderProductSyncMode == PreorderProductSyncMode.SYNC_AS_PREORDER &&
                BrandLinkPreorderSyncSettingQueries.usesPreorderSignal(
                    session = session,
                    dbPreorderSyncSetting = dbPreorderSyncSetting,
                    preorderSignalSource = PreorderSignalSource.PREORDER_APP,
                )
        }
    }

    override fun isLinkingWithSellingPlanSyncEnabled(posLinkId: Id<DbPosLink>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            findActiveBrandLinkWithSellingPlanSyncEnabled(session, posLinkId)?.linkState == BrandLinkState.LINKING
        }
    }

    fun isActiveLinkWithSellingPlanSyncEnabled(posLinkId: Id<DbPosLink>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            findActiveBrandLinkWithSellingPlanSyncEnabled(session, posLinkId) != null
        }
    }

    override fun shouldSyncTemplateSuffix(posLinkId: Id<DbPosLink>): Boolean {
        return transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId)
                ?: return@callPrimaryReadOnly false
            settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_TEMPLATE_SUFFIX_SYNC_261202)
        }
    }

    private fun findActiveBrandLinkWithSellingPlanSyncEnabled(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
    ): DbBrandLink? {
        val dbBrandLink = BrandLinkQueries.findActiveByPosLinkId(session, posLinkId) ?: return null
        return dbBrandLink.takeIf { settings.get(it.faire_brand.token, ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110) }
    }

    private fun getSalesChannelPublicationId(): String {
        val publication = faireSalesChannelPublicationProvider.get(posLinkScoping.posCredentials)
        return publication?.id
            ?: throw IllegalStateException(
                "Faire Sales Channel publication not found for posLink=${posLinkScoping.posLinkToken}. " +
                    "The Sales Channel app may no longer be installed on the Shopify store.",
            )
    }
}
