package com.faire.shop_integration

import com.faire.common.TokenType
import com.faire.persistence.DbEntity
import com.faire.persistence.inject.AbstractEntitiesModule
import com.faire.shop_integration.faire.brand.DbFaireBrandBlacklist
import com.faire.shop_integration.faire.brand.DbFaireBrandOrder
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderItem
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderItemCustomization
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderItemDiscount
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionPrice
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionVariation
import com.faire.shop_integration.faire.brand.DbFaireBrandShipment
import com.faire.shop_integration.faire.brand.DbFaireDiscount
import com.faire.shop_integration.faire.brand.DbFaireTaxItem
import com.faire.shop_integration.faire.brand.DbShopifyBannerDismissal
import com.faire.shop_integration.faire.brand.DbShopifyCustomerMatch
import com.faire.shop_integration.faire.brand.bestseller_nudge.DbBestsellerNudgeMissingDraftDismissal
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import com.faire.shop_integration.faire.brand.catalog.import_rules.DbPosBrandImportRule
import com.faire.shop_integration.faire.brand.catalog.pipeline.DbBrandShopifyCatalogImportProgress
import com.faire.shop_integration.faire.brand.catalog.sync.DbProductAutoCreationAndStatusSyncMigrations
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionPendingLink
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequest
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequestOption
import com.faire.shop_integration.faire.brand.entity_resolution.DbBrandEntityResolutionRequestState
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.sync.variant_import.DbBrandPosProductOptionImportMetadata
import com.faire.shop_integration.faire.brand.widget.DbFaireDirectShopifyWidgetSetting
import com.faire.shop_integration.faire.shipments.DbFaireBrandShippingZone
import com.faire.shop_integration.link.brand.DbBrandInboundApplicationLink
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLinkDefaultUserInfo
import com.faire.shop_integration.link.brand.DbBrandLinkReleaseStatuses
import com.faire.shop_integration.link.brand.DbBrandLinkShopifyPerformanceTrackingSetting
import com.faire.shop_integration.link.brand.preorder_sync.DbBrandLinkPreorderKeyword
import com.faire.shop_integration.link.brand.preorder_sync.DbBrandLinkPreorderSignalSource
import com.faire.shop_integration.link.brand.preorder_sync.DbBrandLinkPreorderSyncSetting
import com.faire.shop_integration.link.brand.preorder_sync.DbPreorderSyncClassifiedProductOption
import com.faire.shop_integration.syncpos.common.persistence.DbPosDraftOrder
import com.faire.shop_integration.syncpos.common.persistence.DbShopifySalesChannelMigrationInfo
import kotlin.reflect.KClass

/**
 * Registers the entities owned by `shop-integration-brands-shopify` so that dependents can bind them without reaching back
 * into the shop-integration root.
 */
internal object BrandsShopifyEntitiesModule : AbstractEntitiesModule() {
    override val entities: Set<KClass<out DbEntity>> = setOf(
        DbBestsellerNudgeMissingDraftDismissal::class,
        DbBrandCatalogImport::class,
        DbBrandEntityResolutionPendingLink::class,
        DbBrandEntityResolutionRequest::class,
        DbBrandEntityResolutionRequestOption::class,
        DbBrandEntityResolutionRequestState::class,
        DbBrandInboundApplicationLink::class,
        DbBrandLink::class,
        DbBrandLinkDefaultUserInfo::class,
        DbBrandLinkPreorderKeyword::class,
        DbBrandLinkPreorderSignalSource::class,
        DbBrandLinkPreorderSyncSetting::class,
        DbBrandLinkReleaseStatuses::class,
        DbBrandLinkShopifyPerformanceTrackingSetting::class,
        DbBrandOrderFulfillmentSyncStatus::class,
        DbBrandPosProductOptionImportMetadata::class,
        DbBrandProductOptionMatch::class,
        DbBrandShopifyCatalogImportProgress::class,
        DbFaireBrandBlacklist::class,
        DbFaireBrandOrder::class,
        DbFaireBrandOrderItem::class,
        DbFaireBrandOrderItemCustomization::class,
        DbFaireBrandOrderItemDiscount::class,
        DbFaireBrandOrderMatch::class,
        DbFaireBrandProduct::class,
        DbFaireBrandProductOption::class,
        DbFaireBrandProductOptionPrice::class,
        DbFaireBrandProductOptionVariation::class,
        DbFaireBrandShipment::class,
        DbFaireBrandShippingZone::class,
        DbFaireDirectShopifyWidgetSetting::class,
        DbFaireDiscount::class,
        DbFaireTaxItem::class,
        DbPosBrandImportRule::class,
        DbPosDraftOrder::class,
        DbPreorderSyncClassifiedProductOption::class,
        DbProductAutoCreationAndStatusSyncMigrations::class,
        DbShopifyBannerDismissal::class,
        DbShopifyCustomerMatch::class,
        DbShopifySalesChannelMigrationInfo::class,
    )

    override val entityTokenTypes: Map<TokenType, KClass<out DbEntity>> = mapOf(
        TokenType.RETAILER_POS_BRAND_LINK to DbBrandLink::class,
    )
}
