package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_PRODUCT_CREATION_WITH_STARTING_INVENTORY_261020
import com.faire.shop_integration.faire.brand.sync.inventory.SyncedPosLocationResolver.SelectedLocation
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver
import com.faire.shop_integration.syncpos.common.persistence.DbPosLocation
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.InventoryCountQueries
import com.faire.shop_integration.syncpos.common.persistence.PosLocationQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)

private const val EXTERNAL_OPTION_ID_CHUNK_SIZE = 50

/**
 * Works out how Shopify inventory maps to Faire on-hand units. Product creation uses this, and so does the inventory
 * push for brands with ENABLE_SHOPIFY_PRODUCT_CREATION_WITH_STARTING_INVENTORY_261020 on, so the units a product
 * starts with match what the push sends afterwards.
 */
@Singleton
internal class ShopifyInventoryUnitsResolver @Inject constructor(
    private val settings: Settings,
    private val shopifyProductCaseSizeResolver: ShopifyProductCaseSizeResolver,
) {
    fun resolveSelectedLocationExternalIds(session: ReadSession, dbBrandLink: DbBrandLink): Set<String> {
        return SyncedPosLocationResolver.resolve(
            inventorySyncMode = dbBrandLink.inventorySyncMode,
            brandLinkToken = dbBrandLink.token,
            selectedLocations = {
                dbBrandLink.inventorySyncPosLocations.map {
                    SelectedLocation(externalId = it.external_id, isActive = it.status == DbPosLocation.Status.ACTIVE)
                }
            },
            activeLocationExternalIds = { PosLocationQueries.findActiveExternalIds(session, dbBrandLink.pos_link.id).toSet() },
        )
    }

    fun shouldUseLegacyCasePackLogic(session: ReadSession, dbBrandLink: DbBrandLink): Boolean {
        return dbBrandLink.shopifySellingMethodUpdatedAt == null &&
            settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_INVENTORY_SYNC_BY_CASE_SIZING_250617)
    }

    /**
     * Converts Shopify units to Faire units by multiplying by the case size Faire sells in, using the same rules
     * the inventory push has always used, including the legacy case-pack path. Callers work out
     * [shouldUseLegacyCasePackLogic] once per brand link rather than per variant.
     */
    fun toFaireUnits(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        posUnits: Long,
        faireProductUnitMultiplier: Long?,
        shouldUseLegacyCasePackLogic: Boolean,
    ): Long {
        if (shouldUseLegacyCasePackLogic) {
            if (faireProductUnitMultiplier == null) {
                logger.warn("Should multiply by case size but missing unit multiplier for brand link ${dbBrandLink.token}")
            }
            return posUnits * (faireProductUnitMultiplier ?: 1)
        }

        val effectiveCaseSize = shopifyProductCaseSizeResolver.resolve(
            shopifySellingMethod = dbBrandLink.shopifySellingMethod,
            faireProductUnitMultiplier = faireProductUnitMultiplier,
            defaultCaseSize = dbBrandLink.defaultCaseSize.toLong(),
        )
        return posUnits * effectiveCaseSize
    }

    /**
     * Starting on-hand units for each variant of a product about to be created on Faire, keyed by Shopify variant
     * external id. Catalogs uses them to set the product's first sale state. Without them every variant starts
     * untracked, which counts as in stock, so an out-of-stock product goes on sale at creation and stamps
     * firstPurchasableAt, using up its 30 days in the brand page "New" tab before it can be bought.
     *
     * - Inventory sync off for the brand link, or the setting off: no entries. No push would ever correct a 0.
     * - Untracked Shopify variant: no entry, so it stays untracked and always orderable.
     * - Tracked with a stored count: that count across the synced locations, in Faire units.
     * - Tracked without a count yet: 0. The inventory push corrects it once a count arrives.
     */
    fun resolveStartingAvailableUnitsByExternalId(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        dbPosProductOptions: List<DbPosProductOption>,
        faireProductUnitMultiplier: Long?,
    ): Map<String, Long> {
        if (!dbBrandLink.inventory_sync_enabled ||
            !settings.get(dbBrandLink.faire_brand.token, ENABLE_SHOPIFY_PRODUCT_CREATION_WITH_STARTING_INVENTORY_261020)
        ) {
            return mapOf()
        }

        val trackedExternalIds = dbPosProductOptions.filter { it.track_inventory != false }.map { it.external_id }
        if (trackedExternalIds.isEmpty()) {
            return mapOf()
        }

        val selectedLocationExternalIds = resolveSelectedLocationExternalIds(session, dbBrandLink)
        val shouldUseLegacyCasePackLogic = shouldUseLegacyCasePackLogic(session, dbBrandLink)
        val posUnitsByExternalId = trackedExternalIds.chunked(EXTERNAL_OPTION_ID_CHUNK_SIZE).flatMap { externalIdChunk ->
            InventoryCountQueries.getTotalQuantitiesByPosProductOptionExternalIds(
                session = session,
                posLinkId = dbBrandLink.pos_link.id,
                selectedLocationExternalIds = selectedLocationExternalIds,
                posProductOptionExternalIds = externalIdChunk,
            ).entries
        }.associate { it.key to it.value }

        return trackedExternalIds.associateWith { externalId ->
            toFaireUnits(
                session = session,
                dbBrandLink = dbBrandLink,
                posUnits = posUnitsByExternalId[externalId] ?: 0L,
                faireProductUnitMultiplier = faireProductUnitMultiplier,
                shouldUseLegacyCasePackLogic = shouldUseLegacyCasePackLogic,
            )
        }
    }
}
