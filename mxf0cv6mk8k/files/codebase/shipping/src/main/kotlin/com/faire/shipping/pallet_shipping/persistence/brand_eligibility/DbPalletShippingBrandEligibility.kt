package com.faire.shipping.pallet_shipping.persistence.brand_eligibility

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PALLET_SHIPPING_BRAND_ELIGIBILITY
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "pallet_shipping_brand_eligibilities")
@LoggedEntity
@TagProductArea(ProductArea.SHIPPING)
class DbPalletShippingBrandEligibility :
    DbTimestampedEntity,
    DbExposedEntity<PALLET_SHIPPING_BRAND_ELIGIBILITY> {

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PALLET_SHIPPING_BRAND_ELIGIBILITY>
        protected set

    @get:Transient
    override val id: Id<DbPalletShippingBrandEligibility>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    var isEligibleFromDag: Boolean = false
        protected set

    @Column
    var adminOverride: Boolean? = null
        protected set

    internal constructor(
        brandToken: Token<BRAND>,
        isEligibleFromDag: Boolean,
        adminOverride: Boolean?,
    ) : super() {
        this.token = Token.generate()
        this.brandToken = brandToken
        this.isEligibleFromDag = isEligibleFromDag
        this.adminOverride = adminOverride
    }

    fun isEffectivelyEligible(): Boolean = adminOverride ?: isEligibleFromDag

    fun updateIsEligibleFromDag(session: WriteSession, isEligibleFromDag: Boolean): DbPalletShippingBrandEligibility {
        this.isEligibleFromDag = isEligibleFromDag
        return session.update(this)
    }

    fun updateAdminOverride(session: WriteSession, adminOverride: Boolean?): DbPalletShippingBrandEligibility {
        this.adminOverride = adminOverride
        return session.update(this)
    }

    object Factory {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            isEligibleFromDag: Boolean,
            adminOverride: Boolean?,
        ): DbPalletShippingBrandEligibility {
            return session.save(
                DbPalletShippingBrandEligibility(
                    brandToken = brandToken,
                    isEligibleFromDag = isEligibleFromDag,
                    adminOverride = adminOverride,
                ),
            )
        }
    }
}
