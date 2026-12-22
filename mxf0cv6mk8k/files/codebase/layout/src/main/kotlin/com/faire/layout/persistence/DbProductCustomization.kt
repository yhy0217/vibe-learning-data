package com.faire.layout.persistence

import com.faire.catalogs.products.ProductCustomizationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.entity_version.child_entity.ExecuteParentUpdateOutOfBand
import com.faire.localization.LocalizableStringIdentifier
import com.faire.localization.LocalizableStringIdentifierConverter
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.product.PricingGeoKey
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAllowedValue
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Convert
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@ExecuteParentUpdateOutOfBand
@Table(name = "product_customizations")
internal class DbProductCustomization :
    DbExposedEntity<PRODUCT_CUSTOMIZATION>,
    DbReplicatedEntity<ProductCustomizationEvent>,
    Wireable<ProductCustomization> {
    @Transient
    override val id: Id<DbProductCustomization> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_CUSTOMIZATION>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "product_token", updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", referencedColumnName = "token", insertable = false, updatable = false)
    @NotFound(action = NotFoundAction.IGNORE)
    private var product: DbProduct? = null

    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var type: CustomizationType = CustomizationType.TEXT
        protected set

    @Column(nullable = false)
    var required: Boolean = false

    @Column(nullable = false)
    var minOrderQuantity: Long = 0

    @Column(nullable = false)
    var instructions: String = ""

    @Column
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    var instructionsLocalizableStringId: LocalizableStringIdentifier? = null

    @Column
    var fieldName: String? = null

    @Column
    @Convert(converter = LocalizableStringIdentifierConverter::class)
    var fieldNameLocalizableStringId: LocalizableStringIdentifier? = null

    @Column
    var acceptedFileTypes: String? = null
        protected set

    @Column(name = "allowed_values_json")
    @SerializeAsJson
    var allowedValues: ReplicatedAllowedValues? = null
        protected set

    @Column(nullable = false)
    var retailerInputMaxChars: Long = 0

    @Column(nullable = false)
    var active: Boolean = true

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_customization_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = false,
    )
    val additionalChargeAmounts = mutableListOf<DbProductCustomizationAdditionalChargeAmount>()

    override fun parentEntities(): List<DbEntity>? = listOfNotNull(product)

    override fun getParentEntities(session: ReadSession): List<DbEntity> {
        if (product != null) return listOf(product!!)
        val resolved = ProductsQueries.singleOrNullByTokenForUpdate(session, productToken)
            ?: throw IllegalStateException("Parent DbProduct $productToken not found for DbProductCustomization $token")
        return listOf(resolved)
    }

    override fun toWire(wireAdapter: WireAdapter): ProductCustomization {
        return ProductCustomization(
            token = token.id,
            type = type,
            required = required,
            minOrderQuantity = minOrderQuantity,
            additionalCharges = additionalChargeAmounts.map { wireAdapter.toWire(it) },
            active = active,
            instructions = instructions,
            fieldName = fieldName,
            retailerInputMaxChars = retailerInputMaxChars,
            brandToken = brandToken.id,
            allowedValues = allowedValues?.values.orEmpty().map {
                ProductCustomizationAllowedValue(token = it.token, value_ = it.value)
            },
            acceptedFileTypes = decodeAcceptedFileTypes(acceptedFileTypes),
        )
    }

    override fun sync(event: ProductCustomizationEvent) {
        sourceVersion = event.version
        productToken = event.productToken
        brandToken = event.brandToken
        type = event.type
        required = event.required
        minOrderQuantity = event.minOrderQuantity.quantity
        instructions = event.instructions
        instructionsLocalizableStringId = event.instructionsLocalizableStringId
        if (event.fieldName != null) {
            fieldName = event.fieldName
        }
        if (event.fieldNameLocalizableStringId != null) {
            fieldNameLocalizableStringId = event.fieldNameLocalizableStringId
        }
        retailerInputMaxChars = event.retailerInputMaxChars
        active = event.active
        val acceptedFileTypes = event.acceptedFileTypes
        if (acceptedFileTypes != null) {
            this.acceptedFileTypes = encodeAcceptedFileTypes(acceptedFileTypes)
        }
        val allowedValues = event.allowedValues
        if (allowedValues != null) {
            this.allowedValues = allowedValues
                .asSequence()
                .filter { it.active }
                .sortedBy { it.orderIndex }
                .map { allowedValue ->
                    ReplicatedAllowedValue(
                        token = allowedValue.token.id,
                        value = allowedValue.value,
                        valueLocalizableStringId = allowedValue.valueLocalizableStringId,
                    )
                }
                .toList()
                .takeIf { it.isNotEmpty() }
                ?.let { ReplicatedAllowedValues(values = it) }
        }
    }

    override fun syncChildEntities(session: WriteSession, event: ProductCustomizationEvent) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = additionalChargeAmounts,
            createsAndUpdates = event.additionalChargeAmount.filter { !it.deleted },
            getUniqueIdentifierFromInput = { PricingGeoKey.of(it.country, it.countryGroup?.toCountryGroup()) },
            getUniqueIdentifierFromDbEntity = { it.geoKey },
            createDbEntity = { charge ->
                DbProductCustomizationAdditionalChargeAmount.Factory.create(session, charge, this)
            },
            updateDbEntity = { dbCharge, charge ->
                dbCharge.sync(charge)
                session.update(dbCharge)
            },
            deleteDbEntity = { session.delete(it) },
        )

        session.flush()
    }

    override fun initialize(session: WriteSession, event: ProductCustomizationEvent) {
        token = event.token
    }
}

internal data class ReplicatedAllowedValues(val values: List<ReplicatedAllowedValue>)

internal data class ReplicatedAllowedValue(
    val token: String,
    val value: String,
    val valueLocalizableStringId: LocalizableStringIdentifier? = null,
)

private fun encodeAcceptedFileTypes(types: List<String>): String? =
    types.takeIf { it.isNotEmpty() }?.joinToString(",")

private fun decodeAcceptedFileTypes(encoded: String?): List<String> = encoded?.split(',').orEmpty()
