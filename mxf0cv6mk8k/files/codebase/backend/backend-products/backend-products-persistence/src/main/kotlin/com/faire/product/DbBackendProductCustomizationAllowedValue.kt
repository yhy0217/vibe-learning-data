// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.DbBackendLocalizableEntity
import com.faire.localization.DbBackendTranslation
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version
import javax.persistence.Id as JpaId

@YawnEntity
@TagProductArea(ProductArea.CUSTOMIZABLE_PRODUCTS)
@Entity
@Table(name = "product_customization_allowed_values")
class DbBackendProductCustomizationAllowedValue internal constructor() :
    DbTimestampedEntity(),
    DbBackendLocalizableEntity<DbBackendProductCustomizationAllowedValue.DbLocalizedData>,
    DbExposedEntity<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>,
    DynamoLocalizableWireable<ProductCustomizationAllowedValue>,
    Wireable<ProductCustomizationAllowedValue>,
    IndexedDynamoLocalizable {
    @JpaId
    override lateinit var id: Id<DbBackendProductCustomizationAllowedValue>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_customization_id")
    lateinit var productCustomization: DbBackendProductCustomization
        protected set

    @Column(length = VALUE_MAX_LENGTH, nullable = false)
    lateinit var value: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "value",
        field = LocalizableField.PRODUCT_CUSTOMIZATION_ALLOWED_VALUES__VALUE,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var valueLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column(nullable = false)
    var orderIndex: Int = 0
        protected set

    @Column(nullable = false)
    var active: Boolean = true

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCustomizationAllowedValue")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()
        protected set

    override fun rootEntityToken(): Token<*> = productCustomization.productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.allowedValue(token.id).key

    override fun getTargetLocales(): Set<LocaleKey>? = productCustomization.getTargetLocales()

    override fun parentEntities(): List<DbEntity> = listOf(productCustomization)

    fun sync(
        session: WriteSession,
        productCustomization: DbBackendProductCustomization,
        allowedValue: ProductCustomizationEvent.AllowedValue,
    ) {
        this.productCustomization = productCustomization
        this.value = allowedValue.value
        this.valueLocalizableStringId = allowedValue.valueLocalizableStringId
        this.orderIndex = allowedValue.orderIndex
        this.active = allowedValue.active
        session.update(this)

        syncLocalizedData(session, allowedValue.localizedData)
    }

    internal fun initialize(
        session: WriteSession,
        productCustomization: DbBackendProductCustomization,
        allowedValue: ProductCustomizationEvent.AllowedValue,
    ) {
        this.id = Id.generate()
        this.token = allowedValue.token
        this.productCustomization = productCustomization
        this.value = allowedValue.value
        this.valueLocalizableStringId = allowedValue.valueLocalizableStringId
        this.orderIndex = allowedValue.orderIndex
        this.active = allowedValue.active
        session.save(this)
        syncLocalizedData(session, allowedValue.localizedData)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductCustomizationAllowedValue {
        val localizedData = wireAdapter.getDataForLocale(this)
        return ProductCustomizationAllowedValue(
            token = token.id,
            value_ = localizedData?.valueTranslation?.text ?: value,
        )
    }

    override fun localize(
        proto: ProductCustomizationAllowedValue,
        adapter: WireAdapter,
    ): ProductCustomizationAllowedValue {
        val dbLocalizedData = adapter.getDataForLocale(this)
        return proto.copy(
            value_ = adapter.localize(this, DbBackendProductCustomizationAllowedValue::value)?.ifEmpty { null }
                ?: dbLocalizedData?.valueTranslation?.text
                ?: proto.value_,
        )
    }

    internal fun deleteWithLocalizedData(session: WriteSession) {
        for (dbLocalizedData in localizedData.toList()) {
            session.delete(dbLocalizedData.valueTranslation)
            session.delete(dbLocalizedData)
            localizedData.remove(dbLocalizedData)
        }
        session.delete(this)
    }

    private fun syncLocalizedData(
        session: WriteSession,
        localizedData: List<ProductCustomizationEvent.AllowedValueLocalizedData>,
    ) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = this.localizedData,
            createsAndUpdates = localizedData,
            getUniqueIdentifierFromInput = { it.localeKey },
            getUniqueIdentifierFromDbEntity = { it.localeKey },
            createDbEntity = { data ->
                this.localizedData.add(DbLocalizedData.create(session, this, data))
            },
            updateDbEntity = { dbEntity, data ->
                dbEntity.valueTranslation.syncToTranslation(session, data.valueTranslation)
            },
            deleteDbEntity = { dbEntity ->
                session.delete(dbEntity.valueTranslation)
                session.delete(dbEntity)
                this.localizedData.remove(dbEntity)
            },
        )
    }

    @YawnEntity
    @Entity
    @Table(name = "product_customization_allowed_values_localized_data")
    class DbLocalizedData : DbLocalizedEntity() {
        @JpaId
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productCustomizationAllowedValue: DbBackendProductCustomizationAllowedValue

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var valueTranslation: DbBackendTranslation

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {
            fun create(
                session: WriteSession,
                productCustomizationAllowedValue: DbBackendProductCustomizationAllowedValue,
                localizedData: ProductCustomizationEvent.AllowedValueLocalizedData,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.init(productCustomizationAllowedValue, localizedData.localeKey)
                dbLocalizedData.valueTranslation = DbBackendTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbBackendProductCustomizationAllowedValue::class,
                    localizableEntityId = productCustomizationAllowedValue.id,
                    property = DbLocalizedData::valueTranslation,
                    localeKey = localizedData.localeKey,
                    translation = localizedData.valueTranslation,
                )
                return session.save(dbLocalizedData)
            }
        }
    }

    companion object {
        const val VALUE_MAX_LENGTH = 180

        /** Localizes [proto]'s value from the product's [index] by its token. */
        fun localizeWithIndex(
            proto: ProductCustomizationAllowedValue,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbAllowedValue: () -> DbBackendProductCustomizationAllowedValue?,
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
