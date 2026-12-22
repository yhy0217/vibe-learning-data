package com.faire.catalogs.product_change_history

import com.faire.catalogs.inventory.api.DbEntityWithInventoryLocationToken
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.DbEntity
import com.faire.persistence.ExcludeFromEntityDocs
import com.faire.persistence.Id
import com.faire.product.DbEntityWithProductOptionToken
import com.faire.product.DbEntityWithProductToken
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

/**
 * Test entity that implements [DbEntityWithProductToken], [DbEntityWithProductOptionToken] and
 * [DbEntityWithInventoryLocationToken]. Used to test reference fetching for product option-level entities.
 */
@ProductChangeHistoryLoggedEntity
@YawnEntity
@Entity(name = "test_product_and_option_reference_entities")
@Table(name = "test_product_and_option_reference_entities")
@ExcludeFromEntityDocs
internal class DbTestProductAndOptionReferenceEntity internal constructor() :
    DbEntity,
    DbEntityWithProductToken,
    DbEntityWithProductOptionToken,
    DbEntityWithInventoryLocationToken {

    @javax.persistence.Id
    override var id: Id<DbTestProductAndOptionReferenceEntity> = Id.generate<DbTestProductAndOptionReferenceEntity>()

    @Version
    @Column
    var version: Long = 0

    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = LIFECYCLE_STATE)
    var trackedField: String? = null

    @Column
    override lateinit var associatedProductToken: Token<PRODUCT>

    @Column
    override lateinit var associatedProductOptionToken: Token<PRODUCT_OPTION>

    @Column
    override lateinit var associatedInventoryLocationToken: Token<INVENTORY_LOCATION>

    constructor(
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ) : this() {
        this.associatedProductToken = productToken
        this.associatedProductOptionToken = productOptionToken
        this.associatedInventoryLocationToken = inventoryLocationToken
    }
}
