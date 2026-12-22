@file:TagProductArea(ProductArea.TRANSLATIONS)

package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductCustomization
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.Translation
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_customization_allowed_values")
class DbCatalogProductCustomizationAllowedValue :
    DbTimestampedEntity,
    DbCatalogLocalizableEntity<DbCatalogProductCustomizationAllowedValue.DbLocalizedData>,
    DbExposedEntity<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>,
    DynamoLocalizableWireable<ProductCustomizationAllowedValue>,
    DynamoLocalizableWriter,
    IndexedDynamoLocalizable,
    Wireable<ProductCustomizationAllowedValue> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductCustomizationAllowedValue>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    lateinit var productCustomization: DbCatalogProductCustomization
        protected set

    @Column(length = VALUE_MAX_LENGTH, nullable = false)
    lateinit var value: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "value",
        field = LocalizableField.PRODUCT_CUSTOMIZATION_ALLOWED_VALUES__VALUE,
    )
    @Column(nullable = true)
    var valueLocalizableStringId: LocalizableStringIdentifier? = null

    @Column(nullable = false)
    var orderIndex: Int = 0
        protected set

    @Column(nullable = false)
    var active: Boolean = true

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCustomizationAllowedValue", orphanRemoval = true)
    override val localizedData: MutableList<DbLocalizedData> = mutableListOf()

    override fun rootEntityToken(): Token<*> = productCustomization.productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.allowedValue(token.id).key

    override fun shouldBeTranslated(): Boolean = productCustomization.shouldBeTranslated()

    override fun getTargetLocales(): Set<LocaleKey>? = productCustomization.getTargetLocales()

    fun setValue(session: WriteSession, newValue: String, localeKey: LocaleKey) {
        require(newValue.length <= VALUE_MAX_LENGTH) {
            "DbCatalogProductCustomizationAllowedValue.value must be at most $VALUE_MAX_LENGTH characters long"
        }
        value = newValue
        setNonNullableField(session, localeKey, newValue, DbLocalizedData::valueTranslation)
    }

    fun updateOrderIndex(newOrderIndex: Int) {
        orderIndex = newOrderIndex
    }

    fun createLocalizedData(
        session: WriteSession,
        localeKey: LocaleKey,
    ) {
        val dbLocalizedData = DbLocalizedData.create(
            session = session,
            productCustomizationAllowedValue = this,
            localeKey = localeKey,
            valueTranslation = Translation.userProvided(text = value),
        )
        localizedData.add(dbLocalizedData)
    }

    override fun parentEntities(): List<DbEntity> = listOf(productCustomization)

    override fun localize(
        proto: ProductCustomizationAllowedValue,
        adapter: WireAdapter,
    ): ProductCustomizationAllowedValue {
        val dbLocalizedData by lazy { adapter.getDataForLocale(this) }
        return proto.copy(
            value_ = adapter.localize(this, DbCatalogProductCustomizationAllowedValue::value)?.ifEmpty { null }
                ?: dbLocalizedData?.valueTranslation?.text
                ?: proto.value_,
        )
    }

    override fun toWire(wireAdapter: WireAdapter): ProductCustomizationAllowedValue {
        val localizedData = wireAdapter.getDataForLocale(this)
        return ProductCustomizationAllowedValue(
            token = token.id,
            value_ = localizedData?.valueTranslation?.text ?: value,
        )
    }

    private constructor(
        dbProductCustomization: DbCatalogProductCustomization,
        value: String,
        orderIndex: Int,
    ) : super() {
        require(value.length <= VALUE_MAX_LENGTH) {
            "DbCatalogProductCustomizationAllowedValue.value must be at most $VALUE_MAX_LENGTH characters long"
        }
        this.id = Id.generate()
        this.token = Token.generate()
        this.productCustomization = dbProductCustomization
        this.value = value
        this.orderIndex = orderIndex
        this.valueLocalizableStringId = LocalizableStringIdentifier.generate()
    }

    @YawnEntity
    @Entity
    @Table(name = "product_customization_allowed_values_localized_data")
    class DbLocalizedData : DbLocalizedEntity() {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productCustomizationAllowedValue: DbCatalogProductCustomizationAllowedValue
            internal set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var valueTranslation: DbCatalogTranslation

        override fun getTargetLocales(): Set<LocaleKey>? =
            productCustomizationAllowedValue.getTargetLocales()

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {
            fun create(
                session: WriteSession,
                productCustomizationAllowedValue: DbCatalogProductCustomizationAllowedValue,
                localeKey: LocaleKey,
                valueTranslation: Translation,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.init(productCustomizationAllowedValue, localeKey)
                dbLocalizedData.valueTranslation = productCustomizationAllowedValue.createTranslation(
                    session = session,
                    property = DbLocalizedData::valueTranslation,
                    text = valueTranslation.text,
                    localeKey = localeKey,
                )
                return session.save(dbLocalizedData)
            }
        }
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbProductCustomization: DbCatalogProductCustomization,
            value: String,
            orderIndex: Int,
            localeKey: LocaleKey,
        ): DbCatalogProductCustomizationAllowedValue {
            val dbAllowedValue = session.save(
                DbCatalogProductCustomizationAllowedValue(
                    dbProductCustomization = dbProductCustomization,
                    value = value,
                    orderIndex = orderIndex,
                ),
            )
            dbAllowedValue.createLocalizedData(session, localeKey)
            return dbAllowedValue
        }
    }

    companion object {
        const val VALUE_MAX_LENGTH = 180

        /** Localizes [proto]'s value from the product's [index] by its token. */
        fun localizeWithIndex(
            proto: ProductCustomizationAllowedValue,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbAllowedValue: () -> DbCatalogProductCustomizationAllowedValue?,
        ): ProductCustomizationAllowedValue {
            val dbLocalizedData by lazy { dbAllowedValue()?.let { adapter.getDataForLocale(it) } }
            return proto.copy(
                value_ = proto.token
                    ?.let { adapter.localizeFieldByIndex(index, ProductLocalizationKeyIndex.allowedValue(it)) }
                    ?.ifEmpty { null }
                    ?: dbLocalizedData?.valueTranslation?.text
                    ?: proto.value_,
            )
        }
    }
}
