package com.faire.shop_integration.faire.brand

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.minus
import com.faire.core.money.moneyOf
import com.faire.core.money.plus
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.TaxItem
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import java.math.BigDecimal
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Version

/**
 * Persists subsets of data from tax_items table
 */

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
@Entity
@Table(name = "faire_tax_items")
@LoggedEntity
@YawnEntity
internal class DbFaireTaxItem() : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireTaxItem>
        protected set

    @Column(nullable = false)
    @Version
    var version: Long = 0
        protected set

    @Column
    var initialBrandOrderToken: Token<BRAND_ORDER>? = null

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn
    var faireBrandOrder: DbFaireBrandOrder? = null

    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn
    var faireBrandOrderItem: DbFaireBrandOrderItem? = null

    @Column
    @Enumerated(EnumType.STRING)
    var taxType: TaxItem.Type? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var taxableItemType: TaxItem.TaxableItemType

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var brandTaxTreatment: TaxItem.BrandTaxTreatment

    @Column(nullable = false)
    lateinit var name: String
        protected set

    @Column
    @Enumerated(value = EnumType.STRING)
    var country: Country? = null

    @Column
    @Enumerated(value = EnumType.STRING)
    var state: LegacyStateOrProvince? = null

    @Column
    private var amountCents: Long = 0

    @Column
    lateinit var currency: CurrencyUnit
        protected set

    @Column
    private var brandAmountMinor: Long = 0

    @Column
    lateinit var brandCurrency: CurrencyUnit
        protected set

    @Column
    var refundedAmountCents: Long = 0

    @Column
    var adjustmentAmountCents: Long = 0

    @Column
    var brandAdjustmentAmountMinor: Long = 0

    @Column
    lateinit var taxRate: BigDecimal

    @Column
    var informationalOnly: Boolean = false

    @Column(nullable = false)
    var deleted: Boolean = false

    var brandAmount: FaireMoney
        get() = moneyOf(brandAmountMinor, brandCurrency)
        set(value) {
            brandAmountMinor = value.amountCents!!
            brandCurrency = CurrencyUnit.of(value.currency)
        }

    var retailerAmount: FaireMoney
        get() = moneyOf(amountCents, currency)
        set(value) {
            amountCents = value.amountCents!!
            currency = CurrencyUnit.of(value.currency)
        }

    val retailerRefundedAmount: FaireMoney
        get() = moneyOf(refundedAmountCents, currency)

    val retailerAdjustmentAmount: FaireMoney
        get() = moneyOf(adjustmentAmountCents, currency)

    val retailerEffectiveAmount: FaireMoney
        get() = moneyOf(amountCents - adjustmentAmountCents, currency)

    val retailerPaidAmount: FaireMoney
        get() = retailerEffectiveAmount + retailerRefundedAmount

    val brandAdjustmentAmount: FaireMoney
        get() = moneyOf(brandAdjustmentAmountMinor, brandCurrency)

    val brandEffectiveAmount: FaireMoney
        get() = brandAmount - brandAdjustmentAmount

    constructor(
        name: String,
        retailerAmount: FaireMoney,
        brandAmount: FaireMoney,
        brandAdjustmentAmountMinor: Long,
        adjustmentAmountCents: Long,
        country: Country?,
        state: LegacyStateOrProvince?,
        informationalOnly: Boolean,
        faireBrandOrderItem: DbFaireBrandOrderItem,
        refundedAmountCents: Long,
        taxRate: BigDecimal,
        taxType: TaxItem.Type?,
        taxableItemType: TaxItem.TaxableItemType,
        faireBrandOrder: DbFaireBrandOrder,
        initialBrandOrderToken: Token<BRAND_ORDER>?,
        brandTaxTreatment: TaxItem.BrandTaxTreatment,
    ) : this() {
        this.name = name
        this.brandAdjustmentAmountMinor = brandAdjustmentAmountMinor
        this.retailerAmount = retailerAmount
        this.adjustmentAmountCents = adjustmentAmountCents
        this.brandAmount = brandAmount
        this.country = country
        this.state = state
        this.informationalOnly = informationalOnly
        this.faireBrandOrderItem = faireBrandOrderItem
        this.refundedAmountCents = refundedAmountCents
        this.taxRate = taxRate
        this.taxType = taxType
        this.taxableItemType = taxableItemType
        this.faireBrandOrder = faireBrandOrder
        this.initialBrandOrderToken = initialBrandOrderToken
        this.brandTaxTreatment = brandTaxTreatment
    }
}
