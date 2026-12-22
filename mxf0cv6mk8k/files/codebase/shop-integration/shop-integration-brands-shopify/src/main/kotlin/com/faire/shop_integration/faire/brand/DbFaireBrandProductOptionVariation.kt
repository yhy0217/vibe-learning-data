package com.faire.shop_integration.faire.brand

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_NAME_MAX_LENGTH
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
@YawnEntity
@Entity
@Table(name = "faire_brand_product_option_variations")
@LoggedEntity
internal class DbFaireBrandProductOptionVariation : DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandProductOptionVariation>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    var productOption: DbFaireBrandProductOption? = null
        protected set

    @Column(name = "product_option_id", insertable = true, updatable = false)
    var productOptionId: Id<DbFaireBrandProductOption>? = null
        protected set

    @Column(name = "product_option_token", nullable = false, insertable = true, updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(length = VARIATION_NAME_MAX_LENGTH, updatable = false)
    var name: String = ""
        protected set

    @Column(length = VARIATION_VALUE_MAX_LENGTH, updatable = false)
    var value: String = ""
        protected set

    /**
     * The order of the product variation this product option variation refers to. Used to maintain consistent ordering
     * when displaying or processing product variations.
     *
     * This is a denormalized column because we don't persist the product variation maps.
     */
    @Column
    var productVariationOrder: Int = 0

    @Column
    @Version
    var version: Long = 0
        protected set

    fun asDataClass(): ProductOptionVariation {
        return ProductOptionVariation(name, value, productVariationOrder)
    }

    data class ProductOptionVariation(val name: String, val value: String, val productVariationOrder: Int) {
        fun toUniqueKey(): UniqueKey = UniqueKey(name, value)

        data class UniqueKey(val name: String, val value: String)

        companion object {
            fun fromInternalProto(
                optionVariation: InternalProductOption.Variation,
                productVariationOrder: Int,
            ): ProductOptionVariation? {
                val name = optionVariation.name
                val value = optionVariation.value_

                if (name == null || value == null) {
                    return null
                }

                return ProductOptionVariation(name, value, productVariationOrder)
            }
        }
    }

    companion object {
        fun create(
            session: WriteSession,
            productOption: DbFaireBrandProductOption,
            name: String,
            value: String,
            productVariationOrder: Int,
        ): DbFaireBrandProductOptionVariation {
            val dbVariation = DbFaireBrandProductOptionVariation().apply {
                this.productOption = productOption
                this.productOptionId = productOption.id
                this.productOptionToken = productOption.token
                this.name = name
                this.value = value
                this.productVariationOrder = productVariationOrder
            }
            return session.save(dbVariation)
        }
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            dbFaireBrandProductOption: DbFaireBrandProductOption,
            optionVariation: ProductOptionVariation,
        ): DbFaireBrandProductOptionVariation {
            return create(
                session = session,
                productOption = dbFaireBrandProductOption,
                name = optionVariation.name,
                value = optionVariation.value,
                productVariationOrder = optionVariation.productVariationOrder,
            )
        }
    }
}
