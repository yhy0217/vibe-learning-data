// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductInformationEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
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
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.UNSPECIFIED
import com.faire.yawn.YawnEntity
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_information")
class DbProductInformation() :
    DbTimestampedEntity(),
    DbBackendLocalizableEntity<DbProductInformation.DbLocalizedData>,
    DbReplicatedEntity<ProductInformationEvent>,
    DynamoLocalizableWireable<ProductInformation>,
    Wireable<ProductInformation>,
    IndexedDynamoLocalizable {
    @javax.persistence.Id
    override lateinit var id: Id<DbProductInformation>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(EnumType.STRING)
    var fieldName: ProductInformation.FieldName = UNSPECIFIED
        protected set

    @Column(length = MAX_CONTENT_LENGTH)
    lateinit var fieldContent: String
        protected set

    @LocalizableStringIdField(
        sourceProperty = "fieldContent",
        field = LocalizableField.PRODUCT_INFORMATION__FIELD_CONTENT,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var fieldContentLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    fun setFieldContent(
        session: WriteSession,
        newContent: String,
        localeKey: LocaleKey,
    ) {
        fieldContent = newContent
        setNonNullableField(
            session,
            localeKey,
            fieldContent,
            DbLocalizedData::fieldContentTranslation,
        )
    }

    // Mutable product is required as this entity is a child of `product`.
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    var product: DbBackendProduct? = null
        protected set(value) {
            if (value != null) {
                productId = value.id
            }
            field = value
        }

    @Column(name = "product_token", updatable = false)
    lateinit var productToken: Token<PRODUCT>

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.informationContent(fieldName.name).key

    @Column(name = "product_id")
    @Deprecated("needed to give data science a transition period")
    private var productId: Id<DbBackendProduct>? = null

    override fun parentEntities(): List<DbEntity>? {
        return listOfNotNull(product)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductInformation {
        val dbLocalizedData = wireAdapter.getDataForLocale(this)
        return ProductInformation(
            fieldName = fieldName,
            fieldContent = dbLocalizedData?.fieldContentTranslation?.text ?: fieldContent,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
        )
    }

    override fun localize(proto: ProductInformation, adapter: WireAdapter): ProductInformation {
        val dbLocalizedData = adapter.getDataForLocale(this)
        return proto.copy(
            fieldContent = adapter.localize(this, DbProductInformation::fieldContent)
                ?: dbLocalizedData?.fieldContentTranslation?.text
                ?: proto.fieldContent,
        )
    }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productInformation", cascade = [CascadeType.ALL])
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()

    constructor(
        dbProduct: DbBackendProduct,
        productInformation: ProductInformation,
    ) : this() {
        this.id = Id.generate()
        this.product = dbProduct
        this.productToken = dbProduct.token
        this.fieldName = productInformation.fieldName!!
        this.fieldContent = productInformation.fieldContent!!
    }

    @YawnEntity
    @Entity
    @Table(name = "product_information_localized_data")
    class DbLocalizedData : DbLocalizedEntity() {
        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productInformation: DbProductInformation
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var fieldContentTranslation: DbBackendTranslation

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        // should implement the companion object from
        // DbLocalizedData in DbCatalogProductInformation.kt

        companion object {
            fun create(
                session: WriteSession,
                productInformation: DbProductInformation,
                localizedData: ProductInformationEvent.LocalizedData,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.id = Id.generate()
                dbLocalizedData.productInformation = productInformation
                dbLocalizedData.setLocale(localizedData.localeKey)
                dbLocalizedData.fieldContentTranslation = DbBackendTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbProductInformation::class,
                    localizableEntityId = productInformation.id,
                    property = DbLocalizedData::fieldContentTranslation,
                    localeKey = localizedData.localeKey,
                    translation = localizedData.fieldContentTranslation,
                )

                return session.save(dbLocalizedData)
            }
        }
    }

    fun createLocalizedData(session: WriteSession, localeKey: LocaleKey) {
        val localizedData = DbLocalizedData()
        localizedData.init(this, localeKey)

        localizedData.fieldContentTranslation = DbBackendTranslation.createUserProvided(
            session,
            this,
            DbLocalizedData::fieldContentTranslation,
            fieldContent,
            localeKey,
        )
        session.save(localizedData)
        this.localizedData.add(localizedData)
    }

    override fun sync(event: ProductInformationEvent) {
        sourceVersion = event.version
        fieldName = event.fieldName
        fieldContent = event.fieldContent
        fieldContentLocalizableStringId = event.fieldContentLocalizableStringId
        productToken = event.productToken
    }

    override fun syncChildEntities(session: WriteSession, event: ProductInformationEvent) {
        if (this.product == null) {
            val product = ProductQueries.findByTokenOrNull(session, event.productToken)
            if (product != null) {
                this.product = product
                this.productId = product.id
            }
        }

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = this.localizedData,
            createsAndUpdates = event.localizedData,
            getUniqueIdentifierFromInput = { it.localeKey },
            getUniqueIdentifierFromDbEntity = { it.localeKey },
            createDbEntity = { localizedData ->
                val dbLocalizedData = DbLocalizedData.create(
                    session = session,
                    productInformation = this,
                    localizedData = localizedData,
                )
                this.localizedData.add(dbLocalizedData)
            },
            updateDbEntity = { dbEntity, localizedData ->
                dbEntity.fieldContentTranslation.syncToTranslation(
                    session = session,
                    translation = localizedData.fieldContentTranslation,
                )
            },
            deleteDbEntity = { dbEntity ->
                this.localizedData.remove(dbEntity)
            },
        )
    }

    override fun initialize(session: WriteSession, event: ProductInformationEvent) {
        this.id = Id.generate()
    }

    companion object {
        const val MAX_CONTENT_LENGTH = 2000

        /** Localizes [proto]'s content from the product's [index] by its field name. */
        fun localizeWithIndex(
            proto: ProductInformation,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbInformation: () -> DbProductInformation?,
        ): ProductInformation {
            val dbLocalizedData by lazy { dbInformation()?.let { adapter.getDataForLocale(it) } }
            return proto.copy(
                fieldContent = proto.fieldName
                    ?.let { fieldName ->
                        adapter.localizeFieldByIndex(
                            index = index,
                            key = ProductLocalizationKeyIndex.informationContent(fieldName.name),
                        )
                    }
                    ?: dbLocalizedData?.fieldContentTranslation?.text
                    ?: proto.fieldContent,
            )
        }
    }
}
