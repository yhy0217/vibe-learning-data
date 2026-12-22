package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntry
import com.faire.catalogs.product_change_history.persistence.entities.DbProductChangeHistoryEntryTable
import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.Product.CreatedWith
import com.faire.proto.data.ProductFieldChange
import com.faire.proto.data.ProductFieldChange.ChangeOperation
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.proto.data.ProductFieldChange.FieldType.ON_HAND_INVENTORY
import com.faire.proto.data.ProductFieldChange.FieldType.WHOLESALE_PRICE
import com.google.gson.Gson
import jakarta.inject.Inject
import org.joda.time.DateTime

/**
 * Helper class for creating product change history entries in tests.
 */
class ProductChangeHistoryTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val gson: Gson,
) {
    private var entityIdCounter = 0

    fun recordedChangesFor(productToken: Token<PRODUCT>): List<RecordedChange> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbProductChangeHistoryEntryTable) { entry ->
                addEq(entry.productToken, productToken)
            }.list().map { entry ->
                RecordedChange(
                    entityTableName = entry.entityTableName,
                    entityIdentifier = entry.entityIdentifier,
                    fieldType = entry.fieldType,
                    afterValue = entry.afterValue,
                    inventoryLocationToken = entry.inventoryLocationToken,
                )
            }
        }
    }

    fun createChangeEntries(entries: List<ChangeEntryParams>) {
        transactor.callPrimary { session ->
            for (entry in entries) {
                val dbEntry = DbProductChangeHistoryEntry(
                    token = Token.generate<PRODUCT_CHANGE_HISTORY_ENTRY>(),
                    productToken = entry.productToken,
                    versionId = entry.versionId,
                    changedAt = entry.changedAt,
                    entityTableName = "products",
                    entityIdentifier = entry.entityIdentifier,
                    changeOperation = entry.changeOperation,
                    changeSource = entry.changeSource,
                    changeUserToken = entry.changeUserToken,
                    changeApiPartnerToken = entry.changeApiPartnerToken,
                    productOptionToken = entry.productOptionToken,
                    productOptionName = entry.productOptionName,
                    fieldName = entry.fieldName,
                    fieldType = entry.fieldType,
                    beforeValue = entry.beforeValue?.let { gson.toJson(it) },
                    afterValue = entry.afterValue?.let { gson.toJson(it) },
                    mdc = "test-mdc",
                    mdcRop = "test-mdcRop",
                    inventoryLocationToken = entry.inventoryLocationToken,
                )
                session.save(dbEntry)
            }
        }
    }

    fun createChangeEntry(
        productToken: Token<PRODUCT>,
        versionId: String,
        fieldType: ProductFieldChange.FieldType = LIFECYCLE_STATE,
        fieldName: String,
        beforeValue: Any?,
        afterValue: Any?,
        changedAt: DateTime = clock.currentDateTime(),
        entityIdentifier: String = "entity-123",
        productOptionToken: Token<PRODUCT_OPTION>? = null,
        productOptionName: String? = null,
        changeOperation: ChangeOperation = ChangeOperation.MODIFIED,
        changeUserToken: Token<USER>? = null,
        changeApiPartnerToken: Token<API_PARTNER>? = null,
        changeSource: CreatedWith? = CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
    ) {
        createChangeEntries(
            listOf(
                ChangeEntryParams(
                    productToken = productToken,
                    versionId = versionId,
                    fieldName = fieldName,
                    fieldType = fieldType,
                    beforeValue = beforeValue,
                    afterValue = afterValue,
                    changedAt = changedAt,
                    entityIdentifier = entityIdentifier,
                    productOptionToken = productOptionToken,
                    productOptionName = productOptionName,
                    changeOperation = changeOperation,
                    changeUserToken = changeUserToken,
                    changeApiPartnerToken = changeApiPartnerToken,
                    changeSource = changeSource,
                ),
            ),
        )
    }

    fun lifecycleStateChange(
        productToken: Token<PRODUCT>,
        versionId: String,
        from: Product.LifecycleState,
        to: Product.LifecycleState,
        changedAt: DateTime,
    ): ChangeEntryParams = ChangeEntryParams(
        productToken = productToken,
        versionId = versionId,
        fieldName = "lifecycleState",
        fieldType = LIFECYCLE_STATE,
        beforeValue = from,
        afterValue = to,
        changedAt = changedAt,
        entityIdentifier = "entity-${++entityIdCounter}",
    )

    fun inventoryChange(
        productToken: Token<PRODUCT>,
        versionId: String,
        from: Long,
        to: Long,
        changedAt: DateTime,
    ): ChangeEntryParams = ChangeEntryParams(
        productToken = productToken,
        versionId = versionId,
        fieldName = "onHandInventory",
        fieldType = ON_HAND_INVENTORY,
        beforeValue = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = from,
        ),
        afterValue = InventoryQuantity(
            type = InventoryQuantity.Type.QUANTITY,
            quantity = to,
        ),
        changedAt = changedAt,
        entityIdentifier = "entity-${++entityIdCounter}",
    )

    fun wholesalePriceChange(
        productToken: Token<PRODUCT>,
        versionId: String,
        from: Long,
        to: Long,
        changedAt: DateTime,
    ): ChangeEntryParams = ChangeEntryParams(
        productToken = productToken,
        versionId = versionId,
        fieldName = "wholesalePrice",
        fieldType = WHOLESALE_PRICE,
        beforeValue = from,
        afterValue = to,
        changedAt = changedAt,
        entityIdentifier = "entity-${++entityIdCounter}",
    )

    data class RecordedChange(
        val entityTableName: String,
        val entityIdentifier: String,
        val fieldType: ProductFieldChange.FieldType,
        val afterValue: String?,
        val inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    )

    data class ChangeEntryParams(
        val productToken: Token<PRODUCT>,
        val versionId: String,
        val fieldName: String,
        val fieldType: ProductFieldChange.FieldType = LIFECYCLE_STATE,
        val beforeValue: Any?,
        val afterValue: Any?,
        val changedAt: DateTime,
        val entityIdentifier: String = "entity-123",
        val productOptionToken: Token<PRODUCT_OPTION>? = null,
        val productOptionName: String? = null,
        val changeOperation: ChangeOperation = ChangeOperation.MODIFIED,
        val changeUserToken: Token<USER>? = null,
        val changeApiPartnerToken: Token<API_PARTNER>? = null,
        val changeSource: CreatedWith? = CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY,
        val inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )
}
