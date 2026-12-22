package com.faire.catalogs.product_change_history.service.reading

import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.product_change_history.persistence.entities.ProductChangeHistoryEntryData
import com.faire.catalogs.product_change_history.persistence.queries.ProductChangeHistoryEntryQueries
import com.faire.catalogs.product_change_history.settings.CatalogsProductChangeHistorySettings.EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.ChangeVersion
import com.faire.proto.data.GetProductChangeHistoryVersionResponse
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import com.faire.testing.OpenForTesting
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Service for fetching and parsing product change history for a specific version into the API response.
 */
@Singleton
@TagProductArea(ProductArea.PRODUCT_CHANGE_HISTORY)
@OpenForTesting
internal class ProductChangeHistoryVersionReader @Inject constructor(
    private val transactor: Transactor,
    private val fieldChangeBuilder: ProductFieldChangeBuilder,
    private val productChangeHistoryActorBuilder: ProductChangeHistoryActorBuilder,
    private val productFieldChangeFilter: ProductFieldChangeFilter,
    private val inventoryLocationReader: InventoryLocationReader,
    private val settings: Settings,
) {
    fun getProductChangeHistoryVersion(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        versionId: String,
    ): GetProductChangeHistoryVersionResponse {
        val productChangeHistoryEntries = transactor.callPrimaryReadOnly { session ->
            val entries = ProductChangeHistoryEntryQueries.getChangeEntriesForVersion(
                session = session,
                productToken = productToken,
                versionId = versionId,
                enabledFieldTypes = settings.get(EXPOSED_PRODUCT_HISTORY_FIELD_CHANGE_TYPES),
            )
            val inventoryLocations = getInventoryLocations(
                session = session,
                brandToken = brandToken,
                hasOnHandChanges = entries.any { it.fieldType == ON_HAND_INVENTORY },
            )
            val inventoryLocationsByToken = inventoryLocations.associateBy { it.inventoryLocationToken }
            val brandLocation = inventoryLocations.singleOrNull { it.managedBy == InventoryLocation.ManagedBy.BRAND }
            entries.map { entry ->
                val inventoryLocation = when {
                    // Other fields (price, name, etc.) aren't tracked per location.
                    entry.fieldType != ON_HAND_INVENTORY -> null
                    // Rows logged before this column existed have no token, and are always BRAND changes.
                    entry.inventoryLocationToken == null -> brandLocation
                    else -> inventoryLocationsByToken[entry.inventoryLocationToken?.id]
                }
                entry.toProductChangeHistoryEntryData(inventoryLocation = inventoryLocation)
            }
        }

        if (productChangeHistoryEntries.isEmpty()) {
            return GetProductChangeHistoryVersionResponse()
        }

        return GetProductChangeHistoryVersionResponse(
            changeVersion = buildChangeVersion(versionId, productChangeHistoryEntries),
        )
    }

    private fun getInventoryLocations(
        session: ReadSession,
        brandToken: Token<BRAND>,
        hasOnHandChanges: Boolean,
    ): List<InventoryLocation> {
        if (!hasOnHandChanges || !settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)) {
            return listOf()
        }
        return inventoryLocationReader.getInventoryLocationsInSession(
            session = session,
            brandToken = brandToken,
            managedBy = null,
        )
    }

    private fun buildChangeVersion(
        versionId: String,
        changeEntries: List<ProductChangeHistoryEntryData>,
    ): ChangeVersion {
        val fieldChanges = changeEntries
            .asSequence()
            .filter { productFieldChangeFilter.shouldIncludeEntry(it) }
            .mapNotNull { entry ->
                fieldChangeBuilder.buildFieldChange(entry)
            }
            .sortedWith(ProductFieldChangeSortOrder.optionGroupedComparator())
            .toList()

        // The actor should be the same for all entries in the same version
        val actor = productChangeHistoryActorBuilder.buildActor(changeEntries.first())

        return ChangeVersion(
            versionId = versionId,
            fieldChanges = fieldChanges,
            actor = actor,
            changedAt = changeEntries.maxBy { it.changedAt }.changedAt.millis,
        )
    }
}
