package com.faire.catalogs.product_change_history

import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggedEntity
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.DbEntity
import com.faire.persistence.ExcludeFromEntityDocs
import com.faire.persistence.Id
import com.faire.product.DbEntityWithProductToken
import com.faire.proto.data.ProductFieldChange.FieldType.LIFECYCLE_STATE
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

/**
 * Test entity that only implements DbEntityWithProductToken.
 * Used to test reference fetching for product-level entities.
 */
@ProductChangeHistoryLoggedEntity
@YawnEntity
@Entity(name = "test_product_reference_entities")
@Table(name = "test_product_reference_entities")
@ExcludeFromEntityDocs
internal class DbTestProductReferenceEntity internal constructor() : DbEntity, DbEntityWithProductToken {
    @javax.persistence.Id
    override var id: Id<DbTestProductReferenceEntity> = Id.generate<DbTestProductReferenceEntity>()

    @Version
    @Column
    var version: Long = 0

    @Column
    @ProductChangeHistoryLoggedEntity.Field(fieldType = LIFECYCLE_STATE)
    var trackedField: String? = null

    @Column
    override lateinit var associatedProductToken: Token<PRODUCT>

    constructor(productToken: Token<PRODUCT>) : this() {
        this.associatedProductToken = productToken
    }
}
