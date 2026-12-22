package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.protos.estimateFromName
import com.faire.layout.persistence.DbLayoutProductOptionVariation.LayoutProductOptionVariationId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_NAME_MAX_LENGTH
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.annotation.concurrent.Immutable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table

@YawnEntity
@Immutable
@Entity(name = "product_option_variations")
@Table(name = "product_option_variations")
internal class DbLayoutProductOptionVariation constructor() :
    DbTimestampedEntity(),
    Wireable<ProductVariation>,
    DbEntity,
    DbCompositeKeyEntity<LayoutProductOptionVariationId, DbLayoutProductOptionVariation> {
    @Embeddable
    data class LayoutProductOptionVariationId(
        @Column(name = "product_option_token", nullable = false, insertable = false, updatable = false)
        var productOptionToken: Token<PRODUCT_OPTION>,

        @Column(length = VARIATION_NAME_MAX_LENGTH)
        var name: String,
    ) : CompositeId<DbLayoutProductOptionVariation> {
        override val id: Id<DbLayoutProductOptionVariation>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: LayoutProductOptionVariationId
        protected set

    @Column(name = "product_token", nullable = false, insertable = true, updatable = false)
    lateinit var productToken: Token<PRODUCT>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var productOption: DbProductOption

    @Column(length = VARIATION_VALUE_MAX_LENGTH)
    lateinit var value: String
        protected set

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumns(
        JoinColumn(
            name = "product_token",
            referencedColumnName = "product_token",
            nullable = false,
            insertable = false,
            updatable = false,
        ),
        JoinColumn(
            name = "name",
            referencedColumnName = "name",
            nullable = false,
            insertable = false,
            updatable = false,
        ),
    )
    @NotFound(action = NotFoundAction.IGNORE)
    protected var productVariationMapEntry: DbLayoutProductVariationMapEntry? = null

    override fun toWire(wireAdapter: WireAdapter): ProductVariation {
        return ProductVariation(
            name = cid.name,
            value_ = value,
            type = productVariationMapEntry?.type ?: ProductVariationType.estimateFromName(cid.name),
        )
    }

    constructor(
        productOption: DbProductOption,
        name: String,
        value: String,
        dbLayoutProductVariationMapEntry: DbLayoutProductVariationMapEntry?,
    ) : this() {
        this.productToken = productOption.productToken
        this.cid = LayoutProductOptionVariationId(
            productOptionToken = productOption.token,
            name = name,
        )
        this.value = value
        productVariationMapEntry = dbLayoutProductVariationMapEntry
    }

    /**
     * Checks if the variation proto contains changes to fields that we care about.
     * This is used to skip unnecessary database updates when variation data hasn't actually changed.
     *
     * IMPORTANT: This entity is immutable (name and value are part of constructor).
     * If the entity schema changes, update this method accordingly.
     */
    internal fun hasRelevantChanges(variation: ProductVariation): Boolean {
        return cid.name != variation.name || value != variation.value_
    }
}
