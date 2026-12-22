package com.faire.shipping.persistence

import com.faire.catalogs.products.ProductOptionEvent.ProductVariation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductVariationType
import com.faire.shipping.persistence.DbShippingProductOptionVariation.ShippingProductOptionVariationId
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Entity(name = "shipping_product_option_variations")
@Table(name = "product_option_variations")
internal class DbShippingProductOptionVariation :
    DbTimestampedEntity,
    DbCompositeKeyEntity<ShippingProductOptionVariationId, DbShippingProductOptionVariation> {

    @Embeddable
    internal data class ShippingProductOptionVariationId(
        @Column(name = "product_option_token", nullable = false, updatable = false, length = 32)
        var productOptionToken: Token<PRODUCT_OPTION>,

        @Column(name = "name", nullable = false, updatable = false, length = 255)
        var name: String,

        @Column(name = "value", nullable = false, updatable = false, length = 255)
        var value: String,
    ) : CompositeId<DbShippingProductOptionVariation> {
        override val id: Id<DbShippingProductOptionVariation>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: ShippingProductOptionVariationId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "type", nullable = true, length = 100)
    @Enumerated(EnumType.STRING)
    var variationType: ProductVariationType? = null
        protected set

    @Column(nullable = false)
    var ordering: Int = 0
        protected set

    val productOptionToken: Token<PRODUCT_OPTION>
        get() = cid.productOptionToken

    val name: String
        get() = cid.name

    val value: String
        get() = cid.value

    internal constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        normalizedVariation: NormalizedVariation,
    ) : super() {
        cid = ShippingProductOptionVariationId(
            productOptionToken = productOptionToken,
            name = normalizedVariation.name,
            value = normalizedVariation.value,
        )
        this.brandToken = brandToken
        this.productToken = productToken
        sync(normalizedVariation)
    }

    internal fun sync(normalizedVariation: NormalizedVariation) {
        variationType = normalizedVariation.type
        ordering = normalizedVariation.ordering
    }

    internal fun hasRelevantChanges(normalizedVariation: NormalizedVariation): Boolean {
        return variationType != normalizedVariation.type || ordering != normalizedVariation.ordering
    }

    internal data class NormalizedVariation(
        val name: String,
        val value: String,
        val type: ProductVariationType?,
        val ordering: Int,
    ) {
        val key: Pair<String, String>
            get() = name to value
    }

    internal object Factory {
        fun normalize(variations: List<ProductVariation>): List<NormalizedVariation> {
            return variations.asSequence()
                .distinctBy { it.name to it.value }
                .mapIndexed { index, variation ->
                    NormalizedVariation(
                        name = variation.name,
                        value = variation.value,
                        type = variation.type,
                        ordering = index,
                    )
                }
                .toList()
        }

        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            normalizedVariation: NormalizedVariation,
        ): DbShippingProductOptionVariation {
            return session.save(
                DbShippingProductOptionVariation(
                    productOptionToken = productOptionToken,
                    brandToken = brandToken,
                    productToken = productToken,
                    normalizedVariation = normalizedVariation,
                ),
            )
        }
    }
}
