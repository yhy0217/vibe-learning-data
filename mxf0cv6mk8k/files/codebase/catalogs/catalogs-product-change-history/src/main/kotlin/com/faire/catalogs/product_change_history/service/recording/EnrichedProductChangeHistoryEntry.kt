package com.faire.catalogs.product_change_history.service.recording

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import org.joda.time.DateTime

/**
 * Enriched product change history entry ready for persistence to the database.
 *
 * Enriched with the product option name fetched from the database, version ID, and serialized values.
 * This is the result of enrichment on [RawProductChangeHistoryEntry].
 */
internal data class EnrichedProductChangeHistoryEntry(
    val token: Token<TokenType.PRODUCT_CHANGE_HISTORY_ENTRY>,
    val productToken: Token<TokenType.PRODUCT>,
    val versionId: String,
    val changedAt: DateTime,
    val entityTableName: String,
    val entityIdentifier: String,
    val changeOperation: ProductFieldChange.ChangeOperation,
    val changeSource: Product.CreatedWith?,
    val changeUserToken: Token<TokenType.USER>?,
    val changeApiPartnerToken: Token<TokenType.API_PARTNER>?,
    val productOptionToken: Token<TokenType.PRODUCT_OPTION>?,
    val productOptionName: String?,
    val fieldName: String,
    val fieldType: ProductFieldChange.FieldType,
    val beforeValue: String?,
    val afterValue: String?,
    val mdcOp: String?,
    val mdcRop: String?,
    val inventoryLocationToken: Token<TokenType.INVENTORY_LOCATION>?,
)
