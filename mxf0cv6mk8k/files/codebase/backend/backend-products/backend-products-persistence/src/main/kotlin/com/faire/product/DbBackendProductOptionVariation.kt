// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.estimateFromName
import com.faire.orders.DbOrderProductOptionVariation
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.Table

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS)
@Entity(name = "product_variations")
@Table(name = "product_variations")
@Suppress("EntityClassMustHaveVersionOrBeImmutable") // legacy type
class DbBackendProductOptionVariation internal constructor() :
    DbVariationEntity(),
    DbEntity,
    DbOrderProductOptionVariation {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductOptionVariation>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    var productOption: DbBackendProductOption? = null
        protected set

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    fun nameIsEqualToTrimmed(string: String?): Boolean = name.equals(string?.trim(), ignoreCase = true)

    fun valueIsEqualToTrimmed(string: String?): Boolean = value.equals(string?.trim(), ignoreCase = true)

    @Column(name = "product_variation_map_entry_id")
    private var productVariationMapEntryId: Id<DbBackendProductVariationMapEntry>? = null

    @Column(name = "product_variation_map_entry_value_id")
    private var productVariationMapEntryValueId: Id<DbBackendProductVariationMapEntryValue>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumns(
        JoinColumn(
            name = "productToken",
            referencedColumnName = "productToken",
            nullable = false,
            insertable = false,
            updatable = false,
        ),
        JoinColumn(
            name = "name",
            referencedColumnName = "productVariationMapEntryName",
            nullable = false,
            insertable = false,
            updatable = false,
        ),
        JoinColumn(
            name = "value",
            referencedColumnName = "value",
            nullable = false,
            insertable = false,
            updatable = false,
        ),
    )
    private var productVariationMapEntryValueJoinedByValue: DbBackendProductVariationMapEntryValue? = null

    @NotFound(action = NotFoundAction.IGNORE)
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_variation_map_entry_value_id", insertable = false, updatable = false)
    private var productVariationMapEntryValueById: DbBackendProductVariationMapEntryValue? = null

    var productVariationMapEntryValue: DbBackendProductVariationMapEntryValue?
        get() = productVariationMapEntryValueById ?: productVariationMapEntryValueJoinedByValue
        protected set(value) {
            productVariationMapEntryValueId = value?.id
            productVariationMapEntryId = value?.productVariationMapEntry?.id
            // Hibernate does not automatically update these values within the same transaction, so we need to set them for
            // reads within the transaction. Even though these changes won't be persisted because they have updatable=false.
            productVariationMapEntryValueJoinedByValue = value
            productVariationMapEntryValueById = value
        }

    override val type: ProductVariationType
        get() = productVariationMapEntryValue?.productVariationMapEntry?.type ?: ProductVariationType.estimateFromName(name)

    override fun parentEntities(): List<DbEntity> = listOfNotNull(productOption)

    override fun toWire(wireAdapter: WireAdapter): ProductVariation {
        val localizedName = productVariationMapEntryValue?.let { mapEntryValue ->
            wireAdapter.getDataForLocale(
                localizableEntity = mapEntryValue.productVariationMapEntry,
            )?.nameTranslation?.text
        }
        val localizedValue = productVariationMapEntryValue?.let { mapEntryValue ->
            wireAdapter.getDataForLocale(
                localizableEntity = mapEntryValue,
            )?.valueTranslation?.text
        }
        return ProductVariation(
            name = localizedName ?: name,
            value_ = localizedValue ?: value,
            type = type,
        )
    }

    private constructor(
        name: String,
        value: String,
        dbProductOption: DbBackendProductOption,
        productVariationMapEntryValue: DbBackendProductVariationMapEntryValue?,
    ) : this() {
        this.name = name.trim()
        this.value = value.trim()
        this.productOption = dbProductOption
        this.productToken = dbProductOption.productToken
        this.productVariationMapEntryValue = productVariationMapEntryValue
        this.productVariationMapEntryId = this.productVariationMapEntryValue?.productVariationMapEntry?.id
    }

    companion object {
        fun create(
            session: WriteSession,
            dbProductOption: DbBackendProductOption,
            name: String,
            value: String,
        ): DbBackendProductOptionVariation {
            val dbProductVariation = DbBackendProductOptionVariation(
                name = name,
                value = value,
                dbProductOption = dbProductOption,
                productVariationMapEntryValue = dbProductOption.product?.variationMap?.getSpecificEntryValue(name, value),
            )
            return session.save(dbProductVariation)
        }
    }
}
