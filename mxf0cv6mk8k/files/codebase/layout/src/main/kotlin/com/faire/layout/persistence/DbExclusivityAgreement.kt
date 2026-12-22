package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CUSTOMER
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.currencyUnit
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ExclusivityAgreement
import com.faire.proto.data.Payment
import com.faire.retailers.RadiusCalculator
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.EXCLUSIVITY)
@Entity(name = "layout_exclusivity_agreements")
@Table(name = "exclusivity_agreements")
internal class DbExclusivityAgreement internal constructor() :
    DbExposedEntity<EXCLUSIVITY_AGREEMENT>,
    DbReplicatedEntity<ExclusivityAgreementEvent> {
    @Transient
    override val id: Id<DbExclusivityAgreement> = Id.of(0L)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    override lateinit var token: Token<EXCLUSIVITY_AGREEMENT>
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null

    @Column
    var brandCustomerToken: Token<BRAND_CUSTOMER>? = null

    @Column
    lateinit var brandToken: Token<BRAND>

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: ExclusivityAgreement.State

    @Column
    lateinit var startAt: DateTime

    @Column
    lateinit var endAt: DateTime

    @Column
    lateinit var applicableGeoIndex: String

    @Column
    var resolution: Int = RadiusCalculator.DEFAULT_PRODUCTION_ZONE_DATA.resolution

    @Column
    var layers: Int = RadiusCalculator.DEFAULT_PRODUCTION_ZONE_DATA.layers

    @Column
    @Enumerated(EnumType.STRING)
    var retailerPaymentState: Payment.State? = null

    @Column
    var minimumSpendAmountCents: Long? = null

    @Column
    var minimumSpendCurrency: CurrencyUnit? = null

    @Column
    var previousAgreementToken: Token<EXCLUSIVITY_AGREEMENT>? = null

    @Column
    var concludedAt: DateTime? = null

    override fun sync(event: ExclusivityAgreementEvent) {
        sourceVersion = event.version
        retailerToken = event.retailerToken
        brandToken = event.brandToken
        state = event.state
        startAt = event.startAt
        endAt = event.endAt
        applicableGeoIndex = event.applicableGeoIndex
        resolution = event.resolution
        layers = event.layers
        brandCustomerToken = event.brandCustomerToken
        retailerPaymentState = event.retailerPaymentState
        minimumSpendAmountCents = event.minimumSpend.amountCents
        minimumSpendCurrency = event.minimumSpend.currencyUnit()
        previousAgreementToken = event.previousAgreementToken
        concludedAt = event.concludedAt
    }

    override fun initialize(session: WriteSession, event: ExclusivityAgreementEvent) {
        this.token = event.token
    }
}
