package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.product.EntryName
import com.faire.product.ProductVariationMapDatabaseConstraints.VALUE_MAX_LENGTH
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table

@YawnEntity
@Immutable
@Entity
@Table(name = "product_variation_map_entry_value_image_joins")
internal class DbLayoutProductVariationMapEntryValueImageJoin constructor() :
    DbEntity,
    DbCompositeKeyEntity<
        DbLayoutProductVariationMapEntryValueImageJoin.DbLayoutProductVariationMapEntryValueImageJoinId,
        DbLayoutProductVariationMapEntryValueImageJoin,
        > {
    @Embeddable
    internal data class DbLayoutProductVariationMapEntryValueImageJoinId(
        @Column(name = "product_token", nullable = false)
        var productToken: Token<PRODUCT>,

        @Column(name = "product_variation_map_entry_name", nullable = false)
        var productVariationMapEntryName: EntryName,

        @Column(name = "value", nullable = false, length = VALUE_MAX_LENGTH)
        var value: String,

        @Column(name = "image_token", updatable = false, nullable = false)
        var imageToken: Token<IMAGE>,
    ) : CompositeId<DbLayoutProductVariationMapEntryValueImageJoin> {
        override val id: Id<DbLayoutProductVariationMapEntryValueImageJoin>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: DbLayoutProductVariationMapEntryValueImageJoinId
        protected set

    constructor(
        dbValue: DbLayoutProductVariationMapEntryValue,
        imageToken: Token<IMAGE>,
    ) : this() {
        this.cid = DbLayoutProductVariationMapEntryValueImageJoinId(
            productToken = dbValue.cid.productToken,
            productVariationMapEntryName = dbValue.cid.productVariationMapEntryName,
            value = dbValue.cid.value,
            imageToken = imageToken,
        )
    }
}
