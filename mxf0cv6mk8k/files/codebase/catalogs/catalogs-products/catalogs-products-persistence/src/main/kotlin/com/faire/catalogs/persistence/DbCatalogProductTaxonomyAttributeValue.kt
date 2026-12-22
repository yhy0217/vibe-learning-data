package com.faire.catalogs.persistence

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttribute.Companion.asServiceEntity
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyAttributeValue.Companion.asServiceEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueEvent
import com.faire.catalogs.taxonomy.ProductTaxonomyAttributeValueLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE_VALUE
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.proto.data.ProductAttributeValueSource
import com.faire.proto.data.ProductTaxonomyAttributeValue
import com.faire.proto.data.TaxonomyAttributeType
import com.faire.proto.data.TaxonomyAttributeType.SELECT_CONSTRAINED_STRING
import com.faire.taxonomy.DbTaxonomyAttribute
import com.faire.taxonomy.DbTaxonomyAttributeValue
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinColumns
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_taxonomy_attribute_values")
class DbCatalogProductTaxonomyAttributeValue :
    DbTimestampedEntity,
    PublishableEntity<ProductTaxonomyAttributeValueEvent>,
    DbCatalogLocalizableEntity<DbCatalogProductTaxonomyAttributeValue.DbLocalizedData>,
    DynamoLocalizableWireable<ProductTaxonomyAttributeValue>,
    DynamoLocalizableWriter,
    IndexedDynamoLocalizable,
    Wireable<ProductTaxonomyAttributeValue> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductTaxonomyAttributeValue>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var product: DbCatalogProduct protected set

    @Column(name = "product_token")
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "taxonomy_attribute_token")
    lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var taxonomyAttribute: DbCatalogTaxonomyAttribute
        protected set

    @Column(name = "taxonomy_attribute_value_token")
    var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>? = null
        protected set

    @Suppress("UnusedPrivateProperty") // Used for @JoinColumn
    @Column(name = "generated_taxonomy_attribute_value_token", insertable = false, updatable = false)
    private lateinit var coalescedTaxonomyAttributeValueToken: String

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "taxonomy_attribute_value_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    @NotFound(action = NotFoundAction.IGNORE)
    var taxonomyAttributeValue: DbCatalogTaxonomyAttributeValue? = null
        protected set

    /**
     * Store attribute value into intValue when the attribute type is PERCENTAGE/INTEGER/DECIMAL
     */
    @Column
    var intValue: Long? = null

    /**
     * Store attribute value into strValue when the attribute type is SHORT_STRING/LONG_STRING
     */
    @Column
    var strValue: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "strValue",
        field = LocalizableField.PRODUCT_TAXONOMY_ATTRIBUTE_VALUES__STR_VALUE,
    )
    @Column(nullable = true)
    var strValueLocalizableStringId: LocalizableStringIdentifier? = null

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.attributeValueStrValue(
            attributeToken = taxonomyAttributeToken.id,
            valueToken = taxonomyAttributeValueToken?.id,
        ).key

    fun setStrValue(
        session: WriteSession,
        newStrValue: String?,
        localeKey: LocaleKey,
    ) {
        strValue = newStrValue
        setNullableField(
            session,
            localeKey,
            newStrValue,
            DbLocalizedData::strValueTranslation,
        )
    }

    @Column
    var deleted: Boolean = false

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var source: ProductAttributeValueSource

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productTaxonomyAttributeValue")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    private constructor(
        dbTaxonomyAttribute: DbTaxonomyAttribute,
        dbProduct: DbCatalogProduct,
        source: ProductAttributeValueSource,
        dbTaxonomyAttributeValue: DbTaxonomyAttributeValue? = null,
        intValue: Long? = null,
        strValue: String? = null,
    ) : super() {
        this.id = Id.generate()
        this.taxonomyAttribute = dbTaxonomyAttribute.asServiceEntity()
        this.taxonomyAttributeToken = dbTaxonomyAttribute.token
        this.taxonomyAttributeValue = dbTaxonomyAttributeValue?.asServiceEntity()
        this.taxonomyAttributeValueToken = dbTaxonomyAttributeValue?.token
        this.intValue = intValue
        this.strValue = strValue
        this.productToken = dbProduct.token
        this.product = dbProduct
        this.brandToken = dbProduct.brandToken
        this.source = source
        this.strValueLocalizableStringId = LocalizableStringIdentifier.generate()
    }

    @YawnEntity
    @Entity
    @Table(name = "product_taxonomy_attribute_values_localized_data")
    class DbLocalizedData() :
        DbLocalizedEntity(),
        PublishableEntity<ProductTaxonomyAttributeValueLocalizedDataEvent> {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0

        @Column(insertable = true, updatable = false, nullable = false)
        lateinit var productToken: Token<PRODUCT>
            protected set

        val brandToken: Token<BRAND>
            get() = productTaxonomyAttributeValue!!.brandToken

        @Column
        lateinit var taxonomyAttributeToken: Token<TAXONOMY_ATTRIBUTE>
            protected set

        @Column
        var taxonomyAttributeValueToken: Token<TAXONOMY_ATTRIBUTE_VALUE>? = null
            protected set

        @Suppress("UnusedPrivateProperty") // Used for @JoinColumn
        @Column(name = "generated_taxonomy_attribute_value_token", insertable = false, updatable = false)
        private lateinit var coalescedTaxonomyAttributeValueToken: String

        @ManyToOne(fetch = FetchType.LAZY)
        @NotFound(action = NotFoundAction.IGNORE)
        @JoinColumns(
            JoinColumn(
                name = "productToken",
                referencedColumnName = "product_token",
                insertable = false,
                updatable = false,
            ),
            JoinColumn(
                name = "taxonomyAttributeToken",
                referencedColumnName = "taxonomy_attribute_token",
                insertable = false,
                updatable = false,
            ),
            JoinColumn(
                name = "generated_taxonomy_attribute_value_token",
                referencedColumnName = "generated_taxonomy_attribute_value_token",
                insertable = false,
                updatable = false,
            ),
            JoinColumn(
                name = "source",
                referencedColumnName = "source",
                insertable = false,
                updatable = false,
            ),
        )
        var productTaxonomyAttributeValue: DbCatalogProductTaxonomyAttributeValue? = null
            protected set

        @Column
        @Enumerated(EnumType.STRING)
        lateinit var source: ProductAttributeValueSource
            protected set

        @OneToOne(fetch = FetchType.LAZY, orphanRemoval = true)
        @JoinColumn
        var strValueTranslation: DbCatalogTranslation? = null

        override fun getEvent(wireAdapter: WireAdapter): ProductTaxonomyAttributeValueLocalizedDataEvent {
            return ProductTaxonomyAttributeValueLocalizedDataEvent(
                version = version,
                productToken = productToken,
                brandToken = productTaxonomyAttributeValue!!.brandToken,
                taxonomyAttributeToken = taxonomyAttributeToken,
                taxonomyAttributeValueToken = taxonomyAttributeValueToken,
                source = source,
                localeKey = localeKey,
                strValueTranslation = strValueTranslation?.toTranslation(),
            )
        }

        private fun setParent(parent: DbCatalogProductTaxonomyAttributeValue) {
            this.productToken = parent.productToken
            this.taxonomyAttributeToken = parent.taxonomyAttributeToken
            this.taxonomyAttributeValueToken = parent.taxonomyAttributeValueToken
            this.source = parent.source
            this.productTaxonomyAttributeValue = parent
        }

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            setParent(parent as DbCatalogProductTaxonomyAttributeValue)
            super<DbLocalizedEntity>.init(parent, localeKey)
        }

        constructor(
            productTaxonomyAttributeValue: DbCatalogProductTaxonomyAttributeValue,
            localeKey: LocaleKey,
        ) : this() {
            this.id = Id.generate()
            setParent(productTaxonomyAttributeValue)
            this.setLocale(localeKey)
        }
    }

    fun createLocalizedData(
        session: WriteSession,
        localeKey: LocaleKey,
    ) {
        val localStrValue = strValue ?: return

        val localizedData = DbLocalizedData(
            productTaxonomyAttributeValue = this,
            localeKey = localeKey,
        )

        localizedData.strValueTranslation = DbCatalogTranslation.createUserProvided(
            session,
            this,
            DbLocalizedData::strValueTranslation,
            localStrValue,
            localeKey,
        )

        session.save(localizedData)
        this.localizedData.add(localizedData)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductTaxonomyAttributeValue {
        val dbLocalizedData = wireAdapter.getDataForLocale(this)
        val taxonomyAttributeValueMsg = taxonomyAttributeValue?.let { wireAdapter.toWire(it) }
        return ProductTaxonomyAttributeValue(
            token = taxonomyAttributeValueMsg?.token,
            slug = taxonomyAttributeValueMsg?.slug,
            value_ = taxonomyAttributeValueMsg?.value_,
            intValue = intValue,
            strValue = dbLocalizedData?.strValueTranslation?.text ?: strValue,
        )
    }

    fun toWire(wireAdapter: WireAdapter, includeSource: Boolean): ProductTaxonomyAttributeValue {
        val dbLocalizedData = wireAdapter.getDataForLocale(this)
        val taxonomyAttributeValueMsg = taxonomyAttributeValue?.let { wireAdapter.toWire(it) }
        return ProductTaxonomyAttributeValue(
            token = taxonomyAttributeValueMsg?.token,
            slug = taxonomyAttributeValueMsg?.slug,
            value_ = taxonomyAttributeValueMsg?.value_,
            intValue = intValue,
            strValue = dbLocalizedData?.strValueTranslation?.text ?: strValue,
            source = if (includeSource) source else null,
        )
    }

    override fun parentEntities(): List<DbEntity>? {
        return listOf(product)
    }

    override fun localize(proto: ProductTaxonomyAttributeValue, adapter: WireAdapter): ProductTaxonomyAttributeValue {
        return localize(
            proto = proto,
            adapter = adapter,
            indexedStrValue = null,
            indexedValue = null,
            dbValue = { this },
        )
    }

    companion object {
        /**
         * Localizes [proto] as [localize] does, resolving its str value and constrained value from the product's [index]
         * first, by the [attributeToken] of the attribute it belongs to.
         */
        fun localizeWithIndex(
            proto: ProductTaxonomyAttributeValue,
            attributeToken: String,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbValue: () -> DbCatalogProductTaxonomyAttributeValue?,
        ): ProductTaxonomyAttributeValue {
            val indexedStrValue = proto.strValue?.let {
                adapter.localizeFieldByIndex(
                    index = index,
                    key = ProductLocalizationKeyIndex.attributeValueStrValue(
                        attributeToken = attributeToken,
                        valueToken = proto.token,
                    ),
                )
            }
            val indexedValue = DbCatalogTaxonomyAttributeValue.localizeWithIndex(
                proto = proto,
                attributeToken = attributeToken,
                adapter = adapter,
                index = index,
                dbValue = { dbValue()?.taxonomyAttributeValue },
            ).value_
            return localize(
                proto = proto,
                adapter = adapter,
                indexedStrValue = indexedStrValue,
                indexedValue = indexedValue,
                dbValue = dbValue,
            )
        }

        private fun localize(
            proto: ProductTaxonomyAttributeValue,
            adapter: WireAdapter,
            indexedStrValue: String?,
            indexedValue: String?,
            dbValue: () -> DbCatalogProductTaxonomyAttributeValue?,
        ): ProductTaxonomyAttributeValue {
            val db by lazy(dbValue)
            val dbLocalizedData by lazy { db?.let { adapter.getDataForLocale(it) } }
            return proto.copy(
                strValue = proto.strValue?.let { rawStrValue ->
                    indexedStrValue
                        ?: db?.let { adapter.localize(it, DbCatalogProductTaxonomyAttributeValue::strValue) }
                        ?: dbLocalizedData?.strValueTranslation?.text
                        ?: rawStrValue
                },
                value_ = proto.value_?.let { rawValue ->
                    indexedValue ?: db?.taxonomyAttributeValue?.let { adapter.toWire(it).value_ } ?: rawValue
                },
            )
        }
    }

    @Singleton
    class Factory @Inject constructor() {
        fun createConstrainedProductTaxonomyAttributeValue(
            session: WriteSession,
            dbTaxonomyAttributeValue: DbTaxonomyAttributeValue,
            dbProduct: DbCatalogProduct,
            source: ProductAttributeValueSource,
        ): DbCatalogProductTaxonomyAttributeValue {
            val dbTaxonomyAttribute = dbTaxonomyAttributeValue.taxonomyAttributeReference
            require(dbTaxonomyAttribute.type == SELECT_CONSTRAINED_STRING)

            return session.save(
                DbCatalogProductTaxonomyAttributeValue(
                    dbTaxonomyAttribute = dbTaxonomyAttribute,
                    dbProduct = dbProduct,
                    source = source,
                    dbTaxonomyAttributeValue = dbTaxonomyAttributeValue,
                ),
            )
        }

        fun createNumericProductTaxonomyAttributeValue(
            session: WriteSession,
            dbTaxonomyAttribute: DbTaxonomyAttribute,
            dbProduct: DbCatalogProduct,
            integerValue: Long,
            source: ProductAttributeValueSource,
        ): DbCatalogProductTaxonomyAttributeValue {
            require(
                dbTaxonomyAttribute.type in listOf(
                    TaxonomyAttributeType.PERCENTAGE,
                    TaxonomyAttributeType.INTEGER,
                    TaxonomyAttributeType.DECIMAL,
                ),
            )

            return session.save(
                DbCatalogProductTaxonomyAttributeValue(
                    dbTaxonomyAttribute = dbTaxonomyAttribute,
                    dbProduct = dbProduct,
                    source = source,
                    intValue = integerValue,
                ),
            )
        }

        fun createStringProductTaxonomyAttributeValue(
            session: WriteSession,
            dbTaxonomyAttribute: DbTaxonomyAttribute,
            dbProduct: DbCatalogProduct,
            stringValue: String,
            source: ProductAttributeValueSource,
            localeKey: LocaleKey,
        ): DbCatalogProductTaxonomyAttributeValue {
            require(dbTaxonomyAttribute.type in listOf(TaxonomyAttributeType.TEXT))

            val dbValue = session.save(
                DbCatalogProductTaxonomyAttributeValue(
                    dbTaxonomyAttribute = dbTaxonomyAttribute,
                    dbProduct = dbProduct,
                    source = source,
                    strValue = stringValue,
                ),
            )
            dbValue.createLocalizedData(session, localeKey)
            return dbValue
        }
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductTaxonomyAttributeValueEvent {
        return ProductTaxonomyAttributeValueEvent(
            version = version,
            productToken = productToken,
            brandToken = brandToken,
            taxonomyAttributeToken = taxonomyAttribute.token,
            taxonomyAttributeValueToken = taxonomyAttributeValue?.token,
            intValue = intValue,
            strValue = strValue,
            strValueLocalizableStringId = strValueLocalizableStringId,
            deleted = deleted,
            source = source,
        )
    }
}
