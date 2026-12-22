package com.faire.shipping.persistence

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.getCountry
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.product.PricingGeoKey
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.ProductOption.Price
import com.faire.shipping.persistence.DbShippingProductOptionPrice.ShippingProductOptionPriceId
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
@Entity(name = "shipping_product_option_prices")
@Table(name = "product_option_prices")
internal class DbShippingProductOptionPrice :
    DbTimestampedEntity,
    DbCompositeKeyEntity<ShippingProductOptionPriceId, DbShippingProductOptionPrice> {

    @Embeddable
    internal data class ShippingProductOptionPriceId(
        @Column(name = "product_option_token", nullable = false, updatable = false, length = 32)
        var productOptionToken: Token<PRODUCT_OPTION>,

        @Column(name = "geo_key", nullable = false, updatable = false, length = 64)
        var geoKey: String,
    ) : CompositeId<DbShippingProductOptionPrice> {
        override val id: Id<DbShippingProductOptionPrice>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: ShippingProductOptionPriceId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = true, length = 3)
    @Enumerated(EnumType.STRING)
    var country: Country? = null
        protected set

    @Column(nullable = true, length = 255)
    @Enumerated(EnumType.STRING)
    var countryGroup: CountryGroup? = null
        protected set

    @Column(nullable = true)
    var wholesalePriceCents: Long? = null
        protected set

    @Column(nullable = true, length = 3)
    var currency: CurrencyUnit? = null
        protected set

    val productOptionToken: Token<PRODUCT_OPTION>
        get() = cid.productOptionToken

    val geoKey: String
        get() = cid.geoKey

    internal constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        normalizedPrice: NormalizedPrice,
    ) : super() {
        cid = ShippingProductOptionPriceId(
            productOptionToken = productOptionToken,
            geoKey = normalizedPrice.geoKey,
        )
        this.brandToken = brandToken
        this.productToken = productToken
        country = normalizedPrice.country
        countryGroup = normalizedPrice.countryGroup
        sync(normalizedPrice)
    }

    internal fun sync(normalizedPrice: NormalizedPrice) {
        wholesalePriceCents = normalizedPrice.wholesalePriceCents
        currency = normalizedPrice.currency
    }

    internal fun hasRelevantChanges(normalizedPrice: NormalizedPrice): Boolean {
        return wholesalePriceCents != normalizedPrice.wholesalePriceCents ||
            currency != normalizedPrice.currency
    }

    internal data class NormalizedPrice(
        val geoKey: String,
        val country: Country?,
        val countryGroup: CountryGroup?,
        val wholesalePriceCents: Long?,
        val currency: CurrencyUnit?,
    )

    internal object Factory {
        fun normalize(prices: List<Price>): List<NormalizedPrice> {
            return prices.asSequence()
                .mapNotNull { price ->
                    val geoConstraint = price.geoConstraint ?: return@mapNotNull null
                    val country = geoConstraint.getCountry()
                    val countryGroup = if (country != null) null else geoConstraint.countryGroup
                    if (country == null && countryGroup == null) {
                        return@mapNotNull null
                    }
                    val amountCents = price.wholesalePrice?.amountCents
                    val currency = price.wholesalePrice?.currency?.toCurrencyUnit()
                    val hasValidWholesalePrice = amountCents != null && currency != null
                    NormalizedPrice(
                        geoKey = PricingGeoKey.of(country = country, countryGroup = countryGroup),
                        country = country,
                        countryGroup = countryGroup,
                        wholesalePriceCents = if (hasValidWholesalePrice) amountCents else null,
                        currency = if (hasValidWholesalePrice) currency else null,
                    )
                }
                .distinctBy { it.geoKey }
                .toList()
        }

        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            normalizedPrice: NormalizedPrice,
        ): DbShippingProductOptionPrice {
            return session.save(
                DbShippingProductOptionPrice(
                    productOptionToken = productOptionToken,
                    brandToken = brandToken,
                    productToken = productToken,
                    normalizedPrice = normalizedPrice,
                ),
            )
        }
    }
}
