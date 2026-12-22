package com.faire.shipments.shipping_profile

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shipments.BrandShippingPreferenceEvent
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "brand_shipping_preferences")
@Table(name = "brand_shipping_preferences")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbBrandShippingPreference :
    DbTimestampedEntity,
    PublishableEntity<BrandShippingPreferenceEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbBrandShippingPreference>
        protected set

    @Column
    @Version
    override var version: Long = 0
        protected set(value) {
            field = value
            sourceVersion = value + 1
        }

    @Column
    var sourceVersion: Long = 0
        protected set

    @Column
    var token: Token<TokenType.BRAND_SHIPPING_PREFERENCE>? = null
        internal set

    @Column(updatable = false)
    lateinit var brandToken: Token<TokenType.BRAND>
        protected set

    /** Note that this column being set to true means that insurance is actually enabled by default */
    @Column
    var shippingInsuranceDisabledByDefault: Boolean = false

    @Column
    var defaultPackagingAndHandlingFeeCents: Long? = null

    @Column
    @Enumerated(EnumType.STRING)
    var defaultShippingFeesTerms: ShippingFeesTerms = ShippingFeesTerms.DEFAULT_SHIPPING_FEES_TERMS

    @Column
    var ddpWhitelisted: Boolean = false

    override fun getEvent(wireAdapter: WireAdapter): BrandShippingPreferenceEvent {
        return BrandShippingPreferenceEvent(
            brandToken = brandToken,
            version = version,
            ddpWhitelisted = ddpWhitelisted,
        )
    }

    private constructor(
        brandToken: Token<TokenType.BRAND>,
        shippingInsuranceDisabledByDefault: Boolean,
        defaultPackagingAndHandlingFeeCents: Long?,
        defaultShippingFeesTerms: ShippingFeesTerms,
        ddpWhitelisted: Boolean,
    ) : super() {
        id = Id.generate()
        token = Token.generate()
        this.brandToken = brandToken
        this.shippingInsuranceDisabledByDefault = shippingInsuranceDisabledByDefault
        this.defaultPackagingAndHandlingFeeCents = defaultPackagingAndHandlingFeeCents
        this.defaultShippingFeesTerms = defaultShippingFeesTerms
        this.ddpWhitelisted = ddpWhitelisted
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<TokenType.BRAND>,
            shippingInsuranceDisabledByDefault: Boolean = false,
            defaultPackagingAndHandlingFeeCents: Long? = null,
            defaultShippingFeesTerms: ShippingFeesTerms = ShippingFeesTerms.DEFAULT_SHIPPING_FEES_TERMS,
            ddpWhitelisted: Boolean = false,
        ): DbBrandShippingPreference {
            return session.save(
                DbBrandShippingPreference(
                    brandToken = brandToken,
                    shippingInsuranceDisabledByDefault = shippingInsuranceDisabledByDefault,
                    defaultPackagingAndHandlingFeeCents = defaultPackagingAndHandlingFeeCents,
                    defaultShippingFeesTerms = defaultShippingFeesTerms,
                    ddpWhitelisted = ddpWhitelisted,
                ),
            )
        }
    }

    enum class ShippingFeesTerms {
        // Brand eligible for upfront DTFs - duties/taxes/fees covered
        UPFRONT_DUTIES_TAXES_FEES,
        // Default shipping fees terms - this is the default terms for duties, taxes, fees. This is not indicative of the exact terms, but
        // should be interpreted as the default terms that Faire has for the brand.
        // Currently, this is DDU
        DEFAULT_SHIPPING_FEES_TERMS,
        @Deprecated("Use UPFRONT_DUTIES_TAXES_FEES instead", ReplaceWith("UPFRONT_DUTIES_TAXES_FEES"))
        DELIVERED_DUTY_PAID,
        @Deprecated("Use DEFAULT_SHIPPING_FEES_TERMS instead", ReplaceWith("DEFAULT_SHIPPING_FEES_TERMS"))
        DELIVERED_AT_PLACE,
    }
}
