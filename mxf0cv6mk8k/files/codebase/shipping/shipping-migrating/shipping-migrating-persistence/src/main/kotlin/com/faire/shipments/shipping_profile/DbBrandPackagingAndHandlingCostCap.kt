package com.faire.shipments.shipping_profile

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.core.money.moneyOf
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity(name = "brand_packaging_and_handling_cost_cap")
@Table(name = "brand_packaging_and_handling_cost_cap")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbBrandPackagingAndHandlingCostCap : DbTimestampedEntity {

    @get:Transient
    override val id: Id<DbBrandPackagingAndHandlingCostCap>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<TokenType.BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var packagingAndHandlingCostCapOverrideMinor: Long? = null

    @Column
    var packagingAndHandlingCostCapOverrideCurrency: CurrencyUnit? = null

    var packagingAndHandlingCostCapOverride: FaireMoney?
        get() = packagingAndHandlingCostCapOverrideMinor?.let { costMinor ->
            packagingAndHandlingCostCapOverrideCurrency?.let { currency ->
                moneyOf(costMinor, currency)
            }
        }
        set(value) {
            packagingAndHandlingCostCapOverrideMinor = value?.amountCents
            packagingAndHandlingCostCapOverrideCurrency = value?.currencyUnit()
        }

    private constructor(
        brandToken: Token<TokenType.BRAND>,
        packagingAndHandlingCostCapOverride: FaireMoney?,
    ) : super() {
        this.brandToken = brandToken
        this.packagingAndHandlingCostCapOverride = packagingAndHandlingCostCapOverride
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<TokenType.BRAND>,
            packagingAndHandlingCostCapOverride: FaireMoney? = null,
        ): DbBrandPackagingAndHandlingCostCap {
            return session.save(
                DbBrandPackagingAndHandlingCostCap(
                    brandToken = brandToken,
                    packagingAndHandlingCostCapOverride = packagingAndHandlingCostCapOverride,
                ),
            )
        }
    }
}
