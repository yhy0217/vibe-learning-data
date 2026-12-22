package com.faire.carts.persistence

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductOptionVariation
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_NAME_MAX_LENGTH
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.proto.data.ProductVariationType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class ProductOptionVariationId(
    @Column(name = "product_option_token", updatable = false, nullable = false)
    var productOptionToken: Token<PRODUCT_OPTION>,

    @Column(updatable = false, nullable = false, length = VARIATION_NAME_MAX_LENGTH)
    var name: String,

    @Column(nullable = false, length = VARIATION_VALUE_MAX_LENGTH)
    var value: String,

    @Transient
    override val id: Id<DbProductOptionVariation> = Id.of(0),
) : CompositeId<DbProductOptionVariation>

@YawnEntity
@Entity
@Table(name = "product_option_variations")
internal class DbProductOptionVariation :
    DbEntity,
    DbCompositeKeyEntity<ProductOptionVariationId, DbProductOptionVariation>,
    ProductOptionVariation {
    @EmbeddedId
    override lateinit var cid: ProductOptionVariationId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_option_token", insertable = false, updatable = false)
    lateinit var productOption: DbProductOption

    @Column(name = "type")
    @Enumerated(EnumType.STRING)
    var variationType: ProductVariationType? = null
        protected set

    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    override var nameLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    override var valueLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    override val name: String
        get() = cid.name

    override val value: String
        get() = cid.value

    /**
     * Falls back to a non-SIZE type when the replicated payload carried none, so a missing value can never
     * fail replication. [ProductOptionVariationComposer] only distinguishes [ProductVariationType.SIZE] from
     * everything else, and catalogs resolves the authoritative type from the variation map entry.
     */
    override val type: ProductVariationType
        get() = variationType ?: ProductVariationType.CUSTOM

    fun sync(variation: ProductOptionEvent.ProductVariation) {
        variationType = variation.type
        nameLocalizableStringId = variation.nameLocalizableStringId
        valueLocalizableStringId = variation.valueLocalizableStringId
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            variation: ProductOptionEvent.ProductVariation,
        ): DbProductOptionVariation {
            val dbEntity = DbProductOptionVariation()
            dbEntity.cid = ProductOptionVariationId(
                productOptionToken = productOptionToken,
                name = variation.name,
                value = variation.value,
            )
            dbEntity.variationType = variation.type
            dbEntity.nameLocalizableStringId = variation.nameLocalizableStringId
            dbEntity.valueLocalizableStringId = variation.valueLocalizableStringId
            session.save(dbEntity)
            return dbEntity
        }
    }
}
