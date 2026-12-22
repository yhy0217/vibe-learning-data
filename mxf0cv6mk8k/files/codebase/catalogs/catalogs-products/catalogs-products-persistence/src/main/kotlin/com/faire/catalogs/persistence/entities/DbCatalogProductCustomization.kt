package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAdditionalChargeAmount
import com.faire.catalogs.persistence.entities.DbCatalogProductCustomizationAllowedValue
import com.faire.catalogs.persistence.entities.DbProductReference
import com.faire.catalogs.persistence.entities.DbProductReference.Companion.toProductReference
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.persistence.service.ProductCustomizationContentHasher
import com.faire.catalogs.persistence.translations.entities.DbCatalogLocalizableEntity
import com.faire.catalogs.persistence.translations.entities.DbCatalogTranslation
import com.faire.catalogs.products.ProductCustomizationDefaults.DEFAULT_RETAILER_INPUT_MAX_CHARS
import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.catalogs.products.ProductCustomizationEvent.LocalizedData
import com.faire.catalogs.products.customization.service.ProductCustomizationService
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.nullIfEmpty
import com.faire.core.cache.DynamoLocalizableWireable
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.localization.DbBaseLocalizedData
import com.faire.localization.DbLocalizableEntity
import com.faire.localization.DbLocalizedEntity
import com.faire.localization.DynamoLocalizableWriter
import com.faire.localization.IndexedDynamoLocalizable
import com.faire.localization.LocaleKey
import com.faire.localization.LocalizableField
import com.faire.localization.LocalizableStringIdField
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizationKeyIndexEntries
import com.faire.localization.Translation
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.product.ProductLocalizationKeyIndex
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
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
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.OneToOne
import javax.persistence.OrderBy
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_customizations")
@ExecuteParentUpdateOutOfBand
@LoggedEntity
class DbCatalogProductCustomization :
    DbTimestampedEntity,
    DbCatalogLocalizableEntity<DbCatalogProductCustomization.DbLocalizedData>,
    PublishableEntity<ProductCustomizationEvent>,
    DbExposedEntity<PRODUCT_CUSTOMIZATION>,
    Wireable<ProductCustomization>,
    DynamoLocalizableWireable<ProductCustomization>,
    DynamoLocalizableWriter,
    IndexedDynamoLocalizable {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductCustomization>

    @Column
    @Version
    override var version: Long = 0

    @Column(updatable = false)
    override lateinit var token: Token<PRODUCT_CUSTOMIZATION>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    var product: DbProductReference? = null

    @Column(updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    override fun rootEntityToken(): Token<*> = productToken

    override fun shouldBeTranslated(): Boolean = product?.states?.isPublished == true

    override fun getTargetLocales(): Set<LocaleKey>? =
        if (product?.states?.isPublished == true) null else setOf()

    @Column
    @Enumerated(value = EnumType.STRING)
    var type = CustomizationType.TEXT

    @Column(nullable = false)
    var required: Boolean = false

    @Column
    var minOrderQuantity: Quantity = Quantity.Zero

    @Column(nullable = false)
    var instructions: String = ""
        protected set

    @LocalizableStringIdField(
        sourceProperty = "instructions",
        field = LocalizableField.PRODUCT_CUSTOMIZATIONS__INSTRUCTIONS,
    )
    @Column(nullable = true)
    var instructionsLocalizableStringId: LocalizableStringIdentifier? = null

    @Column
    var fieldName: String? = null
        protected set

    @LocalizableStringIdField(
        sourceProperty = "fieldName",
        field = LocalizableField.PRODUCT_CUSTOMIZATIONS__FIELD_NAME,
    )
    @Column(nullable = true)
    var fieldNameLocalizableStringId: LocalizableStringIdentifier? = null

    @Column
    var acceptedFileTypes: String? = null

    @Column
    var retailerInputMaxChars: Long = DEFAULT_RETAILER_INPUT_MAX_CHARS

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.CORE_DATA)
    @Column
    var active: Boolean = true

    @Column
    var orderIndex: Int = 0
        internal set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_customization_id", updatable = false, insertable = false)
    val allAdditionalChargeAmounts = mutableListOf<DbCatalogProductCustomizationAdditionalChargeAmount>()

    val additionalChargeAmounts: List<DbCatalogProductCustomizationAdditionalChargeAmount>
        get() = allAdditionalChargeAmounts.filter { !it.deleted }

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_customization_id", updatable = false, insertable = false)
    @OrderBy("orderIndex")
    val allAllowedValues = mutableListOf<DbCatalogProductCustomizationAllowedValue>()

    // In-memory filter/sort is fine: products cap at ~5 active customization fields
    // (MAX_ACTIVE_CUSTOMIZATION_FIELDS) and each LIST field holds only a handful of allowed values.
    val allowedValues: List<DbCatalogProductCustomizationAllowedValue>
        get() = allAllowedValues.filter { it.active }.sortedBy { it.orderIndex }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCustomization", orphanRemoval = true)
    override val localizedData: MutableList<DbLocalizedData> = mutableListOf()

    fun setInstructions(session: WriteSession, newInstructions: String, localeKey: LocaleKey) {
        instructions = newInstructions
        setNonNullableField(session, localeKey, instructions, DbLocalizedData::instructionsTranslation)
    }

    fun setFieldName(session: WriteSession, newFieldName: String, localeKey: LocaleKey) {
        fieldName = newFieldName
        setNullableField(session, localeKey, newFieldName, DbLocalizedData::fieldNameTranslation)
    }

    private fun createLocalizedData(
        session: WriteSession,
        localeKey: LocaleKey,
    ) {
        val dbLocalizedData = DbLocalizedData.create(
            session = session,
            productCustomization = this,
            localizedData = LocalizedData(
                localeKey = localeKey,
                instructionsTranslation = Translation.userProvided(text = instructions),
            ),
            fieldNameTranslation = fieldName?.let { Translation.userProvided(text = it) },
        )
        localizedData.add(dbLocalizedData)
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
            brandToken = product?.brandToken?.id,
        )
    }

    override fun parentEntities(): List<DbEntity> {
        return listOfNotNull(product)
    }

    override val localizationKey: String
        get() = ProductLocalizationKeyIndex.customizationInstructions(token.id).key

    override fun buildLocalizationKeyIndex(
        builder: LocalizationKeyIndexEntries.Builder,
    ): LocalizationKeyIndexEntries.Builder {
        return builder
            .add(this)
            .addAll(allowedValues)
    }

    override fun localize(proto: ProductCustomization, adapter: WireAdapter): ProductCustomization {
        val dbLocalizedData by lazy { adapter.getDataForLocale(this) }
        val dbAllowedValuesByToken = allowedValues.associateBy { it.token.id }
        return proto.copy(
            instructions = adapter.localize(this, DbCatalogProductCustomization::instructions)?.nullIfEmpty()
                ?: dbLocalizedData?.instructionsTranslation?.text
                ?: proto.instructions,
            fieldName = adapter.localize(this, DbCatalogProductCustomization::fieldName)?.nullIfEmpty()
                ?: dbLocalizedData?.fieldNameTranslation?.text
                ?: proto.fieldName,
            allowedValues = proto.allowedValues.map { protoAllowedValue ->
                dbAllowedValuesByToken[protoAllowedValue.token]?.localize(protoAllowedValue, adapter)
                    ?: protoAllowedValue
            },
        )
    }

    fun contentHash(): String = ProductCustomizationContentHasher.hash(
        type = type,
        fieldName = fieldName,
        instructions = instructions,
        acceptedFileTypes = decodeAcceptedFileTypes(acceptedFileTypes),
        activeAllowedValues = allowedValues.map { it.token.id to it.value },
    )

    /**
     * Takes every localizable source field up front: the PostInsert localization listener publishes the inserted
     * values to Dynamo, so a field left at its default here would be published as empty.
     */
    internal constructor(
        dbProduct: DbCatalogProduct,
        orderIndex: Int,
        instructions: String,
        fieldName: String?,
    ) : super() {
        this.id = Id.generate()
        this.product = dbProduct.toProductReference()
        this.productToken = dbProduct.token
        this.brandToken = dbProduct.brandToken
        this.token = Token.generate()
        this.orderIndex = orderIndex
        this.instructions = instructions
        this.instructionsLocalizableStringId = LocalizableStringIdentifier.generate()
        this.fieldName = fieldName
        this.fieldNameLocalizableStringId = LocalizableStringIdentifier.generate()
    }

    @YawnEntity
    @Entity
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
        lateinit var productCustomization: DbCatalogProductCustomization
            internal set

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        lateinit var instructionsTranslation: DbCatalogTranslation

        @OneToOne(fetch = FetchType.LAZY)
        @JoinColumn
        var fieldNameTranslation: DbCatalogTranslation? = null

        override fun getTargetLocales(): Set<LocaleKey>? = productCustomization.getTargetLocales()

        override fun init(parent: DbLocalizableEntity<DbBaseLocalizedData>, localeKey: LocaleKey) {
            this.id = Id.generate()
            super.init(parent, localeKey)
        }

        companion object {
            fun create(
                session: WriteSession,
                productCustomization: DbCatalogProductCustomization,
                localizedData: LocalizedData,
                fieldNameTranslation: Translation? = null,
            ): DbLocalizedData {
                val dbLocalizedData = DbLocalizedData()
                dbLocalizedData.id = Id.generate()
                dbLocalizedData.productCustomization = productCustomization
                dbLocalizedData.setLocale(localizedData.localeKey)
                dbLocalizedData.instructionsTranslation = productCustomization.createTranslation(
                    session = session,
                    property = DbLocalizedData::instructionsTranslation,
                    text = localizedData.instructionsTranslation.text,
                    localeKey = localizedData.localeKey,
                )
                if (fieldNameTranslation != null) {
                    dbLocalizedData.fieldNameTranslation = productCustomization.createTranslation(
                        session = session,
                        property = DbLocalizedData::fieldNameTranslation,
                        text = fieldNameTranslation.text,
                        localeKey = localizedData.localeKey,
                    )
                }
                return session.save(dbLocalizedData)
            }
        }
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductCustomizationEvent {
        return ProductCustomizationEvent(
            token = token,
            version = version,
            productToken = productToken,
            brandToken = brandToken,
            type = type,
            required = required,
            minOrderQuantity = minOrderQuantity,
            instructions = instructions,
            instructionsLocalizableStringId = instructionsLocalizableStringId,
            fieldName = fieldName,
            fieldNameLocalizableStringId = fieldNameLocalizableStringId,
            acceptedFileTypes = decodeAcceptedFileTypes(acceptedFileTypes),
            retailerInputMaxChars = retailerInputMaxChars,
            active = active,
            orderIndex = orderIndex,
            localizedData = localizedData.map { dbData ->
                LocalizedData(
                    localeKey = dbData.localeKey,
                    instructionsTranslation = dbData.instructionsTranslation.toTranslation(),
                    fieldNameTranslation = dbData.fieldNameTranslation?.toTranslation(),
                )
            },
            allowedValues = allAllowedValues.map { dbAllowedValue ->
                ProductCustomizationEvent.AllowedValue(
                    token = dbAllowedValue.token,
                    value = dbAllowedValue.value,
                    orderIndex = dbAllowedValue.orderIndex,
                    active = dbAllowedValue.active,
                    valueLocalizableStringId = dbAllowedValue.valueLocalizableStringId,
                    localizedData = dbAllowedValue.localizedData.map { dbData ->
                        ProductCustomizationEvent.AllowedValueLocalizedData(
                            localeKey = dbData.localeKey,
                            valueTranslation = dbData.valueTranslation.toTranslation(),
                        )
                    },
                )
            },
            additionalChargeAmount = additionalChargeAmounts.map { amount ->
                with(amount) {
                    ProductCustomizationEvent.AdditionalChargeAmount(
                        country = country,
                        countryGroup = countryGroup,
                        chargeAmount = chargeAmount,
                        deleted = deleted,
                    )
                }
            },
        )
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val productCustomizationService: ProductCustomizationService,
    ) {
        fun create(
            session: WriteSession,
            dbProduct: DbCatalogProduct,
            productCustomization: ProductCustomization,
            localeKey: LocaleKey,
        ): DbCatalogProductCustomization {
            checkNotNull(dbProduct.id)

            val dbProductCustomization = DbCatalogProductCustomization(
                dbProduct = dbProduct,
                orderIndex = nextOrderIndex(dbProduct),
                instructions = productCustomization.instructions.orEmpty(),
                fieldName = productCustomization.fieldName,
            )
            session.save(dbProductCustomization)
            dbProductCustomization.createLocalizedData(session, localeKey)

            productCustomizationService.update(
                session = session,
                dbProductCustomization = dbProductCustomization,
                productCustomization = productCustomization,
                localeKey = localeKey,
                replaceAllowedValues = true,
                updateAcceptedFileTypes = true,
            )
            dbProduct.addCustomization(dbProductCustomization)

            return dbProductCustomization
        }

        private fun nextOrderIndex(dbProduct: DbCatalogProduct): Int {
            val maxOrderIndex = dbProduct.getCustomizationsIncludingInactive().maxOfOrNull { it.orderIndex } ?: -1
            return maxOrderIndex + 1
        }
    }

    companion object {
        const val MAX_RETAILER_INPUT_CHARS = 1024L

        /** Localizes [proto]'s instructions, field name, and allowed values from the product's [index] by token. */
        fun localizeWithIndex(
            proto: ProductCustomization,
            adapter: WireAdapter,
            index: ProductLocalizationKeyIndex,
            dbCustomization: () -> DbCatalogProductCustomization?,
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
                    DbCatalogProductCustomizationAllowedValue.localizeWithIndex(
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
            return encoded.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }
    }
}
