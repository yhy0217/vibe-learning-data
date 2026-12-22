package com.faire.carts.persistence

import com.faire.carts.v2.CartProductCustomization
import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION
import com.faire.common.TokenType.PRODUCT_CUSTOMIZATION_ALLOWED_VALUE
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductCustomizationTypeEnum.CustomizationType
import com.faire.yawn.YawnEntity
import com.google.gson.Gson
import javax.persistence.CascadeType
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

private val logger = Logger.getLogger(ProductArea.CUSTOMIZABLE_PRODUCTS)

@YawnEntity
@LoggedEntity
@Entity
@Table(name = "product_customizations")
@IdClass(DbProductCustomization.PrimaryKey::class)
internal class DbProductCustomization :
    DbExposedEntity<PRODUCT_CUSTOMIZATION>,
    Syncable<ProductEvent.Customization> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbProductCustomization> {
        @Column(name = "token")
        private lateinit var token: Token<PRODUCT_CUSTOMIZATION>
    }

    @Column
    @Version
    var version: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_CUSTOMIZATION>
        protected set

    @Transient
    override val id: Id<DbProductCustomization> = Id.of(0)

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "product_token", updatable = false, insertable = false)
    lateinit var product: DbProduct

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productCustomization", cascade = [CascadeType.REMOVE])
    var additionalChargeAmounts = mutableListOf<DbProductCustomizationAdditionalChargeAmount>()

    @Column(name = "product_token", updatable = false)
    lateinit var productToken: Token<PRODUCT>

    @Column
    @Enumerated(value = EnumType.STRING)
    var type = CustomizationType.TEXT

    @Column(nullable = false)
    var required: Boolean = false

    @Column
    var additionalChargeAmountCents: Long = 0

    @Column
    var minOrderQuantity: Long = 0

    @Column
    var active: Boolean = true

    @Column
    var retailerInputMaxChars: Long = 255

    @Column
    var orderIndex: Int = 0

    @Column(name = "allowed_value_tokens")
    private var allowedValueTokensJson: String = "[]"

    val activeAllowedValueTokens: Set<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>
        get() = decodeAllowedValueTokens(allowedValueTokensJson)

    override fun sync(session: WriteSession, event: ProductEvent.Customization) {
        this.type = event.type
        this.required = event.required
        this.minOrderQuantity = event.minOrderQuantity
        this.active = event.active
        this.retailerInputMaxChars = event.retailerInputMaxChars ?: this.retailerInputMaxChars
        this.orderIndex = event.orderIndex ?: this.orderIndex
        val allowedValueTokens = event.allowedValueTokens
        if (allowedValueTokens != null) {
            val encoded = encodeAllowedValueTokens(allowedValueTokens)
            if (encoded.length <= MAX_ALLOWED_VALUE_TOKENS_JSON_LENGTH) {
                this.allowedValueTokensJson = encoded
            } else {
                // Catalogs sends the current active set as a wholesale replace, so keeping the previous value
                // here would risk leaving a revoked token valid. Fail closed instead: no allowed values means
                // every LIST answer is rejected until this is under the column limit, rather than silently
                // accepting a token the product no longer offers.
                logger.error(
                    "Encoded allowed-value tokens exceeded the allowed_value_tokens column limit; this carts " +
                        "replica of the catalogs-owned product customization was synced with an empty " +
                        "allowed-value set",
                    CustomLogDetails.metadata(
                        "productCustomizationToken" to event.token.id,
                        "allowedValueTokenCount" to allowedValueTokens.size,
                        "encodedJsonLength" to encoded.length,
                        "columnLengthLimit" to MAX_ALLOWED_VALUE_TOKENS_JSON_LENGTH,
                    ) + mapOf(LogMetadataKeys.PRODUCT_TOKEN to productToken.id),
                )
                this.allowedValueTokensJson = encodeAllowedValueTokens(listOf())
            }
        }

        syncChildCollection(
            session,
            additionalChargeAmounts,
            event.additionalCharges.associateBy { charge ->
                ProductCustomizationAdditionalChargeAmountId(
                    event.token,
                    charge.geoConstraint!!.country?.name ?: "",
                    charge.geoConstraint!!.countryGroup?.name ?: "",
                )
            },
            { child -> child.cid.copy(id = Id.of(0)) },
            { charge ->
                DbProductCustomizationAdditionalChargeAmount.Factory.create(
                    session = session,
                    charge = charge,
                    dbProductCustomization = this,
                )
            },
        )
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            product: DbProduct,
            event: ProductEvent.Customization,
        ): DbProductCustomization {
            val dbProductCustomization = DbProductCustomization().apply {
                this.token = event.token
                this.product = product
                this.productToken = product.token
                this.sync(session, event)
            }

            session.save(dbProductCustomization)
            return dbProductCustomization
        }
    }

    fun toCartProductCustomization(
        wireAdapter: WireAdapter,
        contentHash: String? = null,
    ): CartProductCustomization = CartProductCustomization(
        brandToken = product.brandToken,
        token = token,
        minOrderQuantity = minOrderQuantity,
        additionalCharges = additionalChargeAmounts.map { wireAdapter.toWire(it) },
        active = active,
        productToken = product.token,
        required = required,
        type = type,
        retailerInputMaxChars = retailerInputMaxChars,
        activeAllowedValueTokens = activeAllowedValueTokens,
        contentHash = contentHash,
    )

    companion object {
        // Matches the allowed_value_tokens VARCHAR(1024) column.
        private const val MAX_ALLOWED_VALUE_TOKENS_JSON_LENGTH = 1024

        private val gson = Gson()

        internal fun encodeAllowedValueTokens(tokens: List<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>>): String =
            gson.toJson(tokens.map { it.id })

        internal fun decodeAllowedValueTokens(encoded: String): Set<Token<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>> {
            val ids = gson.fromJson(encoded, Array<String>::class.java) ?: arrayOf()
            return ids.mapToSet { it.toToken<PRODUCT_CUSTOMIZATION_ALLOWED_VALUE>() }
        }
    }
}
