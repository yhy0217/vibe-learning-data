package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMap
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntry
import com.faire.catalogs.persistence.entities.DbCatalogProductVariationMapEntryValue
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.protos.estimateFromName
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductOptionVariation
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_NAME_MAX_LENGTH
import com.faire.product.ProductVariationDatabaseConstraints.VARIATION_VALUE_MAX_LENGTH
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.ProductVariationType
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.annotation.concurrent.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.Table

@YawnEntity
@Immutable
@Entity(name = "product_option_variations")
@Table(name = "product_option_variations")
class DbCatalogProductOptionVariation :
    DbTimestampedEntity,
    Wireable<ProductVariation>,
    DbEntity,
    ProductOptionVariation {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductOptionVariation>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    var productOption: DbCatalogProductOption? = null
        protected set

    @Column(insertable = true, updatable = false, nullable = true)
    private var productOptionId: Id<DbCatalogProductOption>? = null

    @NotFound(action = NotFoundAction.IGNORE)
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
            referencedColumnName = "name",
            nullable = false,
            insertable = false,
            updatable = false,
        ),
    )
    var productVariationMapEntry: DbCatalogProductVariationMapEntry? = null
        protected set

    @NotFound(action = NotFoundAction.IGNORE)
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
    var productVariationMapEntryValue: DbCatalogProductVariationMapEntryValue? = null

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(length = VARIATION_NAME_MAX_LENGTH)
    override lateinit var name: String
        protected set

    fun nameIsEqualToTrimmed(string: String?): Boolean = name.equals(string?.trim(), ignoreCase = true)

    @Column(length = VARIATION_VALUE_MAX_LENGTH)
    override lateinit var value: String
        protected set

    fun valueIsEqualToTrimmed(string: String?): Boolean = value.equals(string?.trim(), ignoreCase = true)

    override val type: ProductVariationType
        get() = productVariationMapEntry?.type ?: ProductVariationType.estimateFromName(name)

    override val nameLocalizableStringId: LocalizableStringIdentifier?
        get() = productVariationMapEntry?.nameLocalizableStringId

    override val valueLocalizableStringId: LocalizableStringIdentifier?
        get() = productVariationMapEntryValue?.valueLocalizableStringId

    override fun parentEntities(): List<DbEntity> = listOfNotNull(productOption)

    override fun toWire(wireAdapter: WireAdapter): ProductVariation {
        val localizedName = this.productVariationMapEntryValue?.let { entryValue ->
            wireAdapter.getDataForLocale(
                localizableEntity = entryValue.productVariationMapEntry,
            )?.nameTranslation?.text
        }
        val localizedValue = this.productVariationMapEntryValue?.let { entryValue ->
            wireAdapter.getDataForLocale(
                localizableEntity = entryValue,
            )?.valueTranslation?.text
        }
        return ProductVariation(
            name = localizedName ?: name,
            value_ = localizedValue ?: value,
            type = type,
        )
    }

    /**
     * Short circuits in case the value to set does not actually lead to a change
     *
     * It is possible that the potentially new value for this variation does not map to any existing
     * variation map entry.
     * But even in that case if the value string itself leads to a change, then the change will happen
     */
    fun setValueIfNew(session: WriteSession, newValue: String, variationMap: DbCatalogProductVariationMap) {
        val trimmedValue = newValue.trim()
        val entryValueToSet = variationMap.getSpecificEntryValue(name, trimmedValue)

        if (trimmedValue != value || entryValueToSet?.id != productVariationMapEntry?.id) {
            value = trimmedValue
            productVariationMapEntryValue = entryValueToSet
            session.update(this)
        }
    }

    /**
     * Can be used to make product variation not be associated with any product option and entry values
     */
    fun detach() {
        productOption = null
        productOptionId = null
        productVariationMapEntryValue = null
    }

    private constructor(
        productOption: DbCatalogProductOption,
        name: String,
        value: String,
    ) : super() {
        this.id = Id.generate()
        this.productOption = productOption
        this.productOptionId = productOption.id
        this.productToken = productOption.productToken
        this.name = name
        this.value = value
        val mapEntryValue = productOption.product?.variationMap?.getSpecificEntryValue(name, value)
        this.productVariationMapEntry = mapEntryValue?.productVariationMapEntry
        this.productVariationMapEntryValue = mapEntryValue
    }

    @Singleton
    internal class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productVariation: ProductVariation,
            dbProductOption: DbCatalogProductOption,
        ): DbCatalogProductOptionVariation {
            val name = productVariation.name!!.trim()
            val value = productVariation.value_!!.trim()
            val dbProductVariation = DbCatalogProductOptionVariation(
                productOption = dbProductOption,
                name = name,
                value = value,
            )

            return session.save(dbProductVariation)
        }
    }
}
