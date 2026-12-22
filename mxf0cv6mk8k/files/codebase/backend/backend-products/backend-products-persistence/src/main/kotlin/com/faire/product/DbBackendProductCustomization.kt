// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.address.Country
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.nullIfEmpty
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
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
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.orders.DbOrderProductCustomization
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.product.DbBackendProductCustomization.DbLocalizedData
import com.faire.product.references.DbProductReference
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@Entity(name = "product_customizations")
@Table(name = "product_customizations")
@LoggedEntity
@ExecuteParentUpdateOutOfBand
class DbBackendProductCustomization internal constructor() :
    DbTimestampedEntity(),
    DbOrderProductCustomization,
    DbBackendLocalizableEntity<DbLocalizedData>,
    DbReplicatedEntity<ProductCustomizationEvent>,
    DbExposedEntity<PRODUCT_CUSTOMIZATION>,
    DynamoLocalizableWireable<ProductCustomization>,
    Wireable<ProductCustomization>,
    IndexedDynamoLocalizable {

    constructor(
        dbProduct: DbBackendProduct,
    ) : this() {
        token = Token.generate()
        product = dbProduct.toProductReference()
        productToken = dbProduct.token
        brandToken = dbProduct.brandToken
    }
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductCustomization>
        protected set

    @Column
    @Version
    override var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false)
    override lateinit var token: Token<PRODUCT_CUSTOMIZATION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    var product: DbProductReference? = null
        protected set

    @Column(name = "product_token", updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    override fun rootEntityToken(): Token<*> = productToken

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.customizationInstructions(token.id).key

    override fun buildLocalizationKeyIndex(
        builder: LocalizationKeyIndexEntries.Builder,
    ): LocalizationKeyIndexEntries.Builder {
        return builder
            .add(this)
            .addAll(allowedValues)
    }

    @Column(name = "brand_token", updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var type = CustomizationType.TEXT
        protected set

    @Column(nullable = false)
    var required: Boolean = false
        protected set

    @Column
    var minOrderQuantity: Quantity = Quantity.Zero
        protected set

    @Column(nullable = false)
    var instructions: String = ""
        protected set

    @LocalizableStringIdField(
        sourceProperty = "instructions",
        field = LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var instructionsLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column
    var fieldName: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "fieldName",
        field = LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME,
    )
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    @Column(nullable = true)
    var fieldNameLocalizableStringId: LocalizableStringIdentifier? = null
        protected set

    @Column
    var acceptedFileTypes: String? = null
        protected set

    @Column
    var retailerInputMaxChars: Long = 255
        protected set

    @Column
    override var active: Boolean = true
        protected set

    @Column
    var orderIndex: Int = 0
        protected set

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCustomization")
    private var _allAdditionalChargeAmounts = mutableListOf<DbBackendProductCustomizationAdditionalChargeAmount>()

    val allAdditionalChargeAmounts: List<DbBackendProductCustomizationAdditionalChargeAmount>
        get() = _allAdditionalChargeAmounts

    val additionalChargeAmounts: List<DbBackendProductCustomizationAdditionalChargeAmount>
        get() = allAdditionalChargeAmounts.filter { !it.deleted }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCustomization")
    private var _allAllowedValues = mutableListOf<DbBackendProductCustomizationAllowedValue>()

    val allAllowedValues: List<DbBackendProductCustomizationAllowedValue>
        get() = _allAllowedValues

    val allowedValues: List<DbBackendProductCustomizationAllowedValue>
        get() = allAllowedValues.asSequence().filter { it.active }.sortedBy { it.orderIndex }.toList()

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCustomization")
    override var localizedData: MutableList<DbLocalizedData> = mutableListOf()
        protected set

    @YawnEntity
    @Entity(name = "product_customizations_localized_data")
    @Table(name = "product_customizations_localized_data")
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
        lateinit var productCustomization: DbBackendProductCustomization
            protected set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var instructionsTranslation: DbBackendTranslation

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var fieldNameTranslation: DbBackendTranslation? = null

        override fun getTargetLocales(): Set<LocaleKey>? {
            // Don't bother translating unpublished products.
            return if (productCustomization.product?.states?.isPublished == true) super.getTargetLocales() else setOf()
        }

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {
            fun create(
                session: WriteSession,
                productCustomization: DbBackendProductCustomization,
                localizedData: ProductCustomizationEvent.LocalizedData,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.init(productCustomization, localizedData.localeKey)
                dbLocalizedData.instructionsTranslation = DbBackendTranslation.createForEntity(
                    session = session,
                    localizableEntityKlass = DbBackendProductCustomization::class,
                    localizableEntityId = productCustomization.id,
                    property = DbLocalizedData::instructionsTranslation,
                    localeKey = localizedData.localeKey,
                    translation = localizedData.instructionsTranslation,
                )
                if (localizedData.fieldNameTranslation != null) {
                    dbLocalizedData.fieldNameTranslation = DbBackendTranslation.createForEntity(
                        session = session,
                        localizableEntityKlass = DbBackendProductCustomization::class,
                        localizableEntityId = productCustomization.id,
                        property = DbLocalizedData::fieldNameTranslation,
                        localeKey = localizedData.localeKey,
                        translation = localizedData.fieldNameTranslation!!,
                    )
                }
                return session.save(dbLocalizedData)
            }
        }
    }

    override fun parentEntities(): List<DbEntity> {
        return listOfNotNull(product)
    }

    override fun sync(event: ProductCustomizationEvent) {
        this.token = event.token
        this.sourceVersion = event.version
        this.productToken = event.productToken
        this.brandToken = event.brandToken
        this.type = event.type
        this.required = event.required
        this.minOrderQuantity = event.minOrderQuantity
        this.instructions = event.instructions
        this.instructionsLocalizableStringId = event.instructionsLocalizableStringId
        if (event.fieldName != null) {
            this.fieldName = event.fieldName
        }
        if (event.fieldNameLocalizableStringId != null) {
            this.fieldNameLocalizableStringId = event.fieldNameLocalizableStringId
        }
        val acceptedFileTypes = event.acceptedFileTypes
        if (acceptedFileTypes != null) {
            this.acceptedFileTypes = encodeAcceptedFileTypes(acceptedFileTypes)
        }
        this.retailerInputMaxChars = event.retailerInputMaxChars
        this.active = event.active
        this.orderIndex = event.orderIndex ?: this.orderIndex
    }

    override fun syncChildEntities(session: WriteSession, event: ProductCustomizationEvent) {
        fun getUniqueIdentifier(
            productCustomizationToken: Token<PRODUCT_CUSTOMIZATION>,
            country: Country?,
            countryGroup: ProductPriceCountryGroup?,
        ): String = "$productCustomizationToken:$country:$countryGroup"

        val additionalCharges = event.additionalChargeAmount

        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = allAdditionalChargeAmounts,
            createsAndUpdates = additionalCharges,
            getUniqueIdentifierFromInput = { additionalChargeAmount ->
                getUniqueIdentifier(
                    productCustomizationToken = event.token,
                    country = additionalChargeAmount.country,
                    countryGroup = additionalChargeAmount.countryGroup,
                )
            },
            getUniqueIdentifierFromDbEntity = { dbAdditionalChargeAmount ->
                getUniqueIdentifier(
                    productCustomizationToken = event.token,
                    country = dbAdditionalChargeAmount.country,
                    countryGroup = dbAdditionalChargeAmount.countryGroup,
                )
            },
            createDbEntity = { eventAdditionalCharge ->
                val dbAdditionalCharge = DbBackendProductCustomizationAdditionalChargeAmount()
                dbAdditionalCharge.sync(session, this, eventAdditionalCharge)
                session.save(dbAdditionalCharge)
                _allAdditionalChargeAmounts.add(dbAdditionalCharge)
            },
            updateDbEntity = { additionalCharge, eventAdditionalCharge ->
                additionalCharge.sync(session, this, eventAdditionalCharge)
            },
            deleteDbEntity = { additionalCharge ->
                session.delete(additionalCharge)
                _allAdditionalChargeAmounts.remove(additionalCharge)
            },
            preCreateDbEntities = { session.flush() },
        )

        val allowedValues = event.allowedValues
        if (allowedValues != null) {
            DbEntityCollectionPersistor.updateByUniqueIdentifiers(
                currentDbEntities = allAllowedValues,
                createsAndUpdates = allowedValues,
                getUniqueIdentifierFromInput = { it.token },
                getUniqueIdentifierFromDbEntity = { it.token },
                createDbEntity = { allowedValue ->
                    val dbAllowedValue = DbBackendProductCustomizationAllowedValue()
                    dbAllowedValue.initialize(session, this, allowedValue)
                    _allAllowedValues.add(dbAllowedValue)
                },
                updateDbEntity = { dbAllowedValue, allowedValue ->
                    dbAllowedValue.sync(session, this, allowedValue)
                },
                deleteDbEntity = { dbAllowedValue ->
                    dbAllowedValue.deleteWithLocalizedData(session)
                    _allAllowedValues.remove(dbAllowedValue)
                },
                preCreateDbEntities = { session.flush() },
            )
        }

        syncLocalizedData(session, event.localizedData)
    }

    override fun initialize(session: WriteSession, event: ProductCustomizationEvent) = Unit

    private fun syncLocalizedData(session: WriteSession, localizedData: List<ProductCustomizationEvent.LocalizedData>) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = this.localizedData,
            createsAndUpdates = localizedData,
            getUniqueIdentifierFromInput = { it.localeKey },
            getUniqueIdentifierFromDbEntity = { it.localeKey },
            createDbEntity = { localizedData ->
                this.localizedData.add(DbLocalizedData.create(session, this, localizedData))
            },
            updateDbEntity = { dbEntity, localizedData ->
                dbEntity.instructionsTranslation.syncToTranslation(
                    session = session,
                    translation = localizedData.instructionsTranslation,
                )
                if (localizedData.fieldNameTranslation != null) {
                    if (dbEntity.fieldNameTranslation == null) {
                        dbEntity.fieldNameTranslation = DbBackendTranslation.createForEntity(
                            session = session,
                            localizableEntityKlass = DbBackendProductCustomization::class,
                            localizableEntityId = this.id,
                            property = DbLocalizedData::fieldNameTranslation,
                            localeKey = localizedData.localeKey,
                            translation = localizedData.fieldNameTranslation!!,
                        )
                    }
                    dbEntity.fieldNameTranslation?.syncToTranslation(
                        session = session,
                        translation = localizedData.fieldNameTranslation!!,
                    )
                }
            },
            deleteDbEntity = { dbEntity ->
                this.localizedData.remove(dbEntity)
            },
        )
    }

    override fun toWire(wireAdapter: WireAdapter): ProductCustomization {
        val localizedData = wireAdapter.getDataForLocale(this)
        return ProductCustomization(
            token = token.id,
            additionalCharges = additionalChargeAmounts.map { wireAdapter.toWire(it) },
            type = type,
            instructions = localizedData?.instructionsTranslation?.text ?: instructions,
            fieldName = localizedData?.fieldNameTranslation?.text ?: fieldName,
            allowedValues = allowedValues.map { wireAdapter.toWire(it) },
            acceptedFileTypes = decodeAcceptedFileTypes(acceptedFileTypes),
            retailerInputMaxChars = retailerInputMaxChars,
            required = required,
            minOrderQuantity = minOrderQuantity.quantity,
            active = active,
            brandToken = product!!.brandToken.id,
        )
    }

    override fun localize(proto: ProductCustomization, adapter: WireAdapter): ProductCustomization {
        val dbLocalizedData = adapter.getDataForLocale(this)
        val dbAllowedValuesByToken = allowedValues.associateBy { it.token.id }
        return proto.copy(
            instructions = adapter.localize(this, DbBackendProductCustomization::instructions)
                ?: dbLocalizedData?.instructionsTranslation?.text
                ?: proto.instructions,
            fieldName = adapter.localize(this, DbBackendProductCustomization::fieldName)?.ifEmpty { null }
                ?: dbLocalizedData?.fieldNameTranslation?.text
                ?: proto.fieldName,
            allowedValues = proto.allowedValues.map { protoAllowedValue ->
                dbAllowedValuesByToken[protoAllowedValue.token]?.localize(protoAllowedValue, adapter)
                    ?: protoAllowedValue
            },
        )
    }

    companion object {
        /** Localizes [proto]'s instructions, field name, and allowed values from the product's [index] by token. */
        fun localizeWithIndex(
            proto: ProductCustomization,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbCustomization: () -> DbBackendProductCustomization?,
        ): ProductCustomization {
            val token = proto.token
            val dbLocalizedData by lazy { dbCustomization()?.let { adapter.getDataForLocale(it) } }
            val dbAllowedValuesByToken by lazy {
                dbCustomization()?.allowedValues.orEmpty().associateBy { it.token.id }
            }
            return proto.copy(
                instructions = token
                    ?.let { customizationToken ->
                        adapter.localizeFieldByIndex(
                            index = index,
                            key = ProductLocalizationKeyIndex.customizationInstructions(customizationToken),
                        )
                    }
                    ?.nullIfEmpty()
                    ?: dbLocalizedData?.instructionsTranslation?.text
                    ?: proto.instructions,
                fieldName = token
                    ?.let { customizationToken ->
                        adapter.localizeFieldByIndex(
                            index = index,
                            key = ProductLocalizationKeyIndex.customizationFieldName(customizationToken),
                        )
                    }
                    ?.nullIfEmpty()
                    ?: dbLocalizedData?.fieldNameTranslation?.text
                    ?: proto.fieldName,
                allowedValues = proto.allowedValues.map { protoAllowedValue ->
                    DbBackendProductCustomizationAllowedValue.localizeWithIndex(
                        proto = protoAllowedValue,
                        adapter = adapter,
                        index = index,
                        dbAllowedValue = { protoAllowedValue.token?.let { dbAllowedValuesByToken[it] } },
                    )
                },
            )
        }

        fun encodeAcceptedFileTypes(types: List<String>): String? {
            if (types.isEmpty()) return null
            return types.joinToString(",")
        }

        fun decodeAcceptedFileTypes(encoded: String?): List<String> {
            if (encoded.isNullOrBlank()) return listOf()
            return encoded.split(',').asSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        }
    }
}
