package com.faire.layout.persistence

import com.faire.brand.promos.BrandPromoDiscountAmountEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO
import com.faire.common.toCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.money.moneyOf
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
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
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_promo_discount_amounts")
internal class DbBrandPromoDiscountAmount :
    DbEntity,
    Wireable<BrandPromoDiscountAmount>,
    DbCompositeKeyEntity<DbBrandPromoDiscountAmount.BrandPromoDiscountAmountId, DbBrandPromoDiscountAmount> {
    @Embeddable
    data class BrandPromoDiscountAmountId(
        @Column(name = "brand_promo_token", updatable = false, nullable = false)
        var brandPromoToken: Token<BRAND_PROMO>,

        @Column(nullable = false)
        var currency: CurrencyUnit,
    ) : CompositeId<DbBrandPromoDiscountAmount> {
        override val id: Id<DbBrandPromoDiscountAmount>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandPromoDiscountAmountId
        protected set

    @Column
    protected var amountCents: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_promo_token", referencedColumnName = "token", insertable = false, updatable = false)
    lateinit var brandPromo: DbBrandPromo

    @Column
    @Version
    var version: Long = 0
        protected set

    var discountAmount: FaireMoney
        get() = moneyOf(amountCents, cid.currency)
        set(value) {
            this.amountCents = value.amountCents!!
        }

    private constructor(dbBrandPromo: DbBrandPromo, discountAmount: FaireMoney) : super() {
        cid = BrandPromoDiscountAmountId(
            brandPromoToken = dbBrandPromo.token,
            currency = discountAmount.currency!!.toCurrencyUnit()!!,
        )
        amountCents = discountAmount.amountCents!!
        brandPromo = dbBrandPromo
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
            return session.save(DbBrandPromoDiscountAmount(dbBrandPromo = dbBrandPromo, discountAmount = discountAmount))
        }
    }
}
