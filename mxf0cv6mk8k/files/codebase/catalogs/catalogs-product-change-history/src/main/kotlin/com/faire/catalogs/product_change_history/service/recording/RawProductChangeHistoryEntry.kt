package com.faire.catalogs.product_change_history.service.recording

import com.faire.catalogs.proto.ProductCreationSource
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CHANGE_HISTORY_ENTRY
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.proto.data.ProductFieldChange

/**
 * Raw product change data before enrichment.
 */
internal data class RawProductChangeHistoryEntry(
    val token: Token<PRODUCT_CHANGE_HISTORY_ENTRY>,
    val entityTableName: String,
    val entityId: Id<out DbEntity>,
    val productToken: Token<PRODUCT>,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val fieldName: String,
    val fieldType: ProductFieldChange.FieldType,
    val oldValue: Any?,
    val newValue: Any?,
    val changedAt: Long,
    val changeOperation: ProductFieldChange.ChangeOperation,
    val changeSource: ProductCreationSource?,
    val mdcOp: String?,
    val mdcRop: String?,
    val inventoryLocationToken: Token<INVENTORY_LOCATION>?,
)
