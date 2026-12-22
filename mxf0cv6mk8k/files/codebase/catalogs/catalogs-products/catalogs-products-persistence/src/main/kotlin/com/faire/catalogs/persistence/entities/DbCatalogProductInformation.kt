package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.products.ProductInformationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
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
import com.faire.localization.Translation
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.proto.data.ProductInformation
import com.faire.proto.data.ProductInformation.FieldName.UNSPECIFIED
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.CascadeType
import javax.persistence.Column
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
class DbCatalogProductInformation :
    DbTimestampedEntity,
    PublishableEntity<ProductInformationEvent>,
    DbCatalogLocalizableEntity<DbCatalogProductInformation.DbLocalizedData>,
    DynamoLocalizableWireable<ProductInformation>,
    DynamoLocalizableWriter,
    IndexedDynamoLocalizable,
    Wireable<ProductInformation>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductInformation>

    @Column
    @Version
    override var version: Long = 0
        protected set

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
    @Column(nullable = true)
    var fieldContentLocalizableStringId: LocalizableStringIdentifier? = null

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var product: DbCatalogProduct? = null

    @Column(nullable = false, insertable = true, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productInformation", cascade = [CascadeType.ALL])
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()
        protected set

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.informationContent(fieldName.name).key

    fun setFieldContent(session: WriteSession, newContent: String, localeKey: LocaleKey) {
        fieldContent = newContent
        setNonNullableField(
            session,
            localeKey,
            fieldContent,
            DbLocalizedData::fieldContentTranslation,
        )
    }

    fun createLocalizedData(
        session: WriteSession,
        localeKey: LocaleKey,
    ) {
        val dbLocalizedData = DbLocalizedData.create(
            session = session,
            dbCatalogProductInformation = this,
            localizedData = ProductInformationEvent.LocalizedData(
                localeKey = localeKey,
                fieldContentTranslation = Translation.userProvided(text = fieldContent),
            ),
        )
        localizedData.add(dbLocalizedData)
    }

    override fun parentEntities(): List<DbEntity> = listOfNotNull(product)

    override fun localize(proto: ProductInformation, adapter: WireAdapter): ProductInformation {
        val dbLocalizedData by lazy { adapter.getDataForLocale(this) }
        return proto.copy(
            fieldContent = adapter.localize(this, DbCatalogProductInformation::fieldContent)
                ?: dbLocalizedData?.fieldContentTranslation?.text
                ?: proto.fieldContent,
        )
    }

    private constructor(
        dbProduct: DbCatalogProduct,
        productInformation: ProductInformation,
    ) : super() {
        this.id = Id.generate()
        this.productToken = dbProduct.token
        this.brandToken = dbProduct.brandToken
        this.fieldName = productInformation.fieldName!!
        this.fieldContent = productInformation.fieldContent!!
        this.fieldContentLocalizableStringId = LocalizableStringIdentifier.generate()
    }

    @YawnEntity
    @Entity
    @Table(name = "product_information_localized_data")
    class DbLocalizedData : DbLocalizedEntity() {

        @javax.persistence.Id
        override lateinit var id: Id<DbLocalizedData>
            protected set

        @Column
        @Version
        override var version: Long = 0

        @ManyToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var productInformation: DbCatalogProductInformation
            internal set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var fieldContentTranslation: DbCatalogTranslation

        // NOTE: we are implementing this init method rather than just setting the values in a constructor,
        // since eventually catalogs service will be the source of truth for this entity. When that happens,
        // the framework will call this to initialize entities for all supported locales when saving a newly
        // created parent
        // [DbCatalogProductInformation].  See DbLocalizableEntity.createForNewLocale and [LocalizedEntityCreatedListener]
        // for more information.
        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
            setLocale(localeKey)
        }

        companion object {
            fun create(
                session: WriteSession,
                dbCatalogProductInformation: DbCatalogProductInformation,
                localizedData: ProductInformationEvent.LocalizedData,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.init(dbCatalogProductInformation, localizedData.localeKey)

                dbLocalizedData.fieldContentTranslation = DbCatalogTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbCatalogProductInformation::class,
                    localizableEntityId = dbCatalogProductInformation.id,
                    localizableEntityToken = null,
                    property = DbLocalizedData::fieldContentTranslation,
                    localeKey = localizedData.localeKey,
                    translation = localizedData.fieldContentTranslation,
                )
                return session.save(dbLocalizedData)
            }
        }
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

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbProduct: DbCatalogProduct,
            productInformation: ProductInformation,
            localeKey: LocaleKey,
        ): DbCatalogProductInformation {
            val dbProductInformation = DbCatalogProductInformation(dbProduct, productInformation)
            dbProduct.addInformation(dbProductInformation)
            session.save(dbProductInformation)
            dbProductInformation.createLocalizedData(session, localeKey)
            return dbProductInformation
        }
    }

    companion object {
        const val MAX_CONTENT_LENGTH = 2000

        /** Localizes [proto]'s field content from the product's [index] by its field name. */
        fun localizeWithIndex(
            proto: ProductInformation,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbInformation: () -> DbCatalogProductInformation?,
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

    override fun getEvent(wireAdapter: WireAdapter): ProductInformationEvent {
        return ProductInformationEvent(
            version = version,
            fieldName = fieldName,
            fieldContent = fieldContent,
            fieldContentLocalizableStringId = fieldContentLocalizableStringId,
            productToken = productToken,
            brandToken = brandToken,
            localizedData = localizedData.map { localizedData ->
                ProductInformationEvent.LocalizedData(
                    localeKey = localizedData.localeKey,
                    fieldContentTranslation = localizedData.fieldContentTranslation.toTranslation(),
                )
            },
        )
    }
}
