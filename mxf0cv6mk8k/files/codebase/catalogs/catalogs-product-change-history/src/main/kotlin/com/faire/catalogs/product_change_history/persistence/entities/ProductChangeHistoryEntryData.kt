package com.faire.catalogs.product_change_history.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.API_PARTNER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.proto.data.InventoryLocation
import com.faire.proto.data.Product
import com.faire.proto.data.ProductFieldChange
import org.joda.time.DateTime

/**
 * Data class representing a product change history entry log.
 */
internal data class ProductChangeHistoryEntryData(
    val versionId: String,
    val fieldName: String,
    val fieldType: ProductFieldChange.FieldType,
    val entityIdentifier: String,
    val beforeValue: String?,
    val afterValue: String?,
    val changeOperation: ProductFieldChange.ChangeOperation,
    val productOptionToken: Token<PRODUCT_OPTION>?,
    val productOptionName: String?,
    val changeSource: Product.CreatedWith?,
    val changeUserToken: Token<USER>?,
    val changeApiPartnerToken: Token<API_PARTNER>?,
    val changedAt: DateTime,
    val inventoryLocation: InventoryLocation?,
)
