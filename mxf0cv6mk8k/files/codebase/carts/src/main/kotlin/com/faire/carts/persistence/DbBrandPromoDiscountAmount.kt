package com.faire.carts.persistence

import com.faire.brand.promos.BrandPromoDiscountAmountEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.toCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.moneyOf
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandPromoDiscountAmount
import com.faire.proto.data.FaireMoney
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class BrandPromoDiscountAmountId(
    @Column(name = "brand_promo_token")
    var brandPromoToken: Token<BRAND_PROMO>,

    @Column(name = "currency")
    var currency: CurrencyUnit,

    @Transient
    override val id: Id<DbBrandPromoDiscountAmount> = Id.of(0),
) : CompositeId<DbBrandPromoDiscountAmount>

@YawnEntity
@Entity
@Table(name = "brand_promo_discount_amounts")
internal class DbBrandPromoDiscountAmount :
    DbCompositeKeyEntity<BrandPromoDiscountAmountId, DbBrandPromoDiscountAmount>, Wireable<BrandPromoDiscountAmount> {

    @EmbeddedId
    override lateinit var cid: BrandPromoDiscountAmountId
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(insertable = false, updatable = false)
    lateinit var brandPromo: DbBrandPromo
        protected set

    @Column
    protected var amountCents: Long = 0

    val currency: CurrencyUnit
        get() = cid.currency

    @Column
    @Version
    var version: Long = 0
        protected set

    var discountAmount: FaireMoney
        get() = moneyOf(amountCents, currency)
        set(value) {
            this.amountCents = value.amountCents!!
        }

    fun sync(event: BrandPromoDiscountAmountEvent) {
        discountAmount = event.discountAmount
    }

    override fun toWire(wireAdapter: WireAdapter): BrandPromoDiscountAmount {
        return BrandPromoDiscountAmount(discountAmount = discountAmount)
    }

    internal object Factory {
        fun insert(
            session: WriteSession,
            dbBrandPromo: DbBrandPromo,
            discountAmount: FaireMoney,
        ): DbBrandPromoDiscountAmount {
            val dbAmount = DbBrandPromoDiscountAmount()
            dbAmount.brandPromo = dbBrandPromo
            dbAmount.amountCents = discountAmount.amountCents!!

            dbAmount.cid = BrandPromoDiscountAmountId(
                brandPromoToken = dbBrandPromo.token,
                currency = discountAmount.currency!!.toCurrencyUnit()!!,
            )

            session.save(dbAmount)
            return dbAmount
        }
    }
}
