package com.faire.shop_integration.faire.brand.admin.diagnostics.sections

import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.product.ProductPriceSettings
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_CONTENT_SYNC_FIELD_CONTROLS_260623
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619
import com.faire.settings.ShopIntegrationSetting.PRICE_SYNC_MARGIN_COMPARISON_TOLERANCE
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticContext
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSection
import com.faire.shop_integration.faire.brand.admin.diagnostics.engine.DiagnosticSectionLoader
import com.faire.shop_integration.faire.brand.catalog.PriceConversionSetting
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductContentSyncService.ContentSyncSettings
import com.faire.shop_integration.faire.brand.sync.content_sync.ContentSyncField
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.DbBrandLink.OngoingPriceSyncBehavior
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.shop_integration.link.brand.UntrackedInventoryHandling
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.math.BigDecimal
import java.time.Instant

internal data class SyncSettingsSnapshot(
    val inventorySyncEnabled: Boolean,
    val inventorySyncMode: PosLocationInventorySyncMode,
    val selectedLocations: List<PosLocationFacts>,
    val activeLocationExternalIds: Set<String>,
    val untrackedInventoryHandling: UntrackedInventoryHandling?,
    val untrackedInventoryHandlingSettingOn: Boolean,
    val shopifySellingMethod: ShopifySellingMethod,
    val shopifySellingMethodUpdatedAt: Instant?,
    val caseSizingSettingOn: Boolean,
    val defaultCaseSize: Int,
    val pushPrices: Boolean,
    val ongoingPriceSyncBehavior: OngoingPriceSyncBehavior,
    val retailPricePercentage: Long,
    val wholesalePricePercentage: Long,
    val priceMarginTolerance: BigDecimal,
    val minRetailToWholesaleRatio: Double,
    val maxRetailToWholesaleRatio: Double,
    val contentSyncMasterEnabled: Boolean,
    val contentFieldControlsSettingOn: Boolean,
    val contentFieldToggles: ContentSyncSettings,
    val posProductIdsMatchedToFaireProduct: Set<Id<DbPosProduct>>?,
) {
    private val priceConversionSetting = PriceConversionSetting(retailPricePercentage, wholesalePricePercentage)

    val retailIsSourceOfTruth: Boolean = priceConversionSetting.isRetailPriceSourceOfTruth()

    val wholesaleIsSourceOfTruth: Boolean = priceConversionSetting.isWholesalePriceSourceOfTruth()

    val hasOneSourceOfTruth: Boolean = retailIsSourceOfTruth || wholesaleIsSourceOfTruth

    fun isContentFieldSent(field: ContentSyncField): Boolean =
        contentSyncMasterEnabled && contentFieldToggles.isEnabled(field)
}

internal data class PosLocationFacts(
    val externalId: String,
    val name: String?,
    val active: Boolean,
)

/**
 * The active brand link's sync settings and the brand's runtime settings the sync jobs read. Applies only when the
 * product has exactly one active brand link and at least one variant matched to a Faire product: without those no
 * sync job runs for it.
 */
@Singleton
internal class SyncSettingsSectionLoader @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
) : DiagnosticSectionLoader<SyncSettingsSnapshot> {
    override val section: DiagnosticSection<SyncSettingsSnapshot> = DiagnosticSections.SYNC_SETTINGS

    override val dependsOn: Set<DiagnosticSection<*>> =
        setOf(DiagnosticSections.BRAND_LINKS, DiagnosticSections.PRODUCT_MATCHES)

    override fun load(context: DiagnosticContext): SyncSettingsSnapshot? {
        val activeBrandLink = context[DiagnosticSections.BRAND_LINKS].activeBrandLink ?: return null
        val matches = context[DiagnosticSections.PRODUCT_MATCHES]
        if (matches.matchedFaireProductTokens.isEmpty()) {
            return null
        }
        val brandToken = activeBrandLink.faireBrandToken
        return transactor.callReplicaReadOnly { session ->
            val dbBrandLink = session.load<DbBrandLink>(activeBrandLink.id)
            SyncSettingsSnapshot(
                inventorySyncEnabled = dbBrandLink.inventory_sync_enabled,
                inventorySyncMode = dbBrandLink.inventorySyncMode,
                selectedLocations = dbBrandLink.inventorySyncPosLocations
                    .sortedBy { it.external_id }
                    .map { location ->
                        PosLocationFacts(
                            externalId = location.external_id,
                            name = location.name,
                            active = location.status == DbPosLocation.Status.ACTIVE,
                        )
                    },
                activeLocationExternalIds = PosLocationQueries.findActiveExternalIds(session, dbBrandLink.pos_link.id).toSet(),
                untrackedInventoryHandling = dbBrandLink.untrackedInventoryHandling,
                untrackedInventoryHandlingSettingOn =
                settings.get(brandToken, ENABLE_SHOPIFY_UNTRACKED_INVENTORY_HANDLING_260619),
                shopifySellingMethod = dbBrandLink.shopifySellingMethod,
                shopifySellingMethodUpdatedAt = dbBrandLink.shopifySellingMethodUpdatedAt,
                caseSizingSettingOn = settings.get(brandToken, ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617),
                defaultCaseSize = dbBrandLink.defaultCaseSize,
                pushPrices = dbBrandLink.pushPrices,
                ongoingPriceSyncBehavior = dbBrandLink.ongoingPriceSyncBehavior,
                retailPricePercentage = dbBrandLink.price_conversion_settings.retail_price_percentage,
                wholesalePricePercentage = dbBrandLink.price_conversion_settings.wholesale_price_percentage,
                priceMarginTolerance = settings.get(PRICE_SYNC_MARGIN_COMPARISON_TOLERANCE),
                minRetailToWholesaleRatio = settings.get(brandToken, ProductPriceSettings.MIN_RETAIL_TO_WHOLESALE_PRICE_RATIO),
                maxRetailToWholesaleRatio = settings.get(brandToken, ProductPriceSettings.MAX_RETAIL_TO_WHOLESALE_PRICE_RATIO),
                contentSyncMasterEnabled = dbBrandLink.contentSyncMasterEnabled,
                contentFieldControlsSettingOn = settings.get(brandToken, ENABLE_SHOPIFY_CONTENT_SYNC_FIELD_CONTROLS_260623),
                contentFieldToggles = ContentSyncSettings(
                    pushNames = dbBrandLink.pushNames,
                    pushDescriptions = dbBrandLink.pushDescriptions,
                    pushImages = dbBrandLink.pushImages,
                    pushSku = dbBrandLink.pushSku,
                    pushUpc = dbBrandLink.pushUpc,
                    pushHarmonizedSystemCode = dbBrandLink.pushHarmonizedSystemCode,
                    pushWeight = dbBrandLink.pushWeight,
                    pushCountryOfOrigin = dbBrandLink.pushCountryOfOrigin,
                ),
                posProductIdsMatchedToFaireProduct = matches.singleMatchedFaireProductToken?.let { faireProductToken ->
                    BrandProductOptionMatchQueries.getMatchedPosProductIdsForFaireProductToken(
                        session = session,
                        brandLinkId = dbBrandLink.id,
                        faireProductToken = faireProductToken,
                    )
                },
            )
        }
    }
}
