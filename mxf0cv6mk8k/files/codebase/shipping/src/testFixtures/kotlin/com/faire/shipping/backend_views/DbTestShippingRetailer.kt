package com.faire.shipping.backend_views

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandMarketingEmailsPreference
import com.faire.proto.data.PaymentTerm
import com.faire.retailers.RetailerEvent
import com.faire.retailers.insider.MembershipEligibility
import com.faire.shipping.persistence.entities.DbShippingRetailerBase
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity(name = "test_shipping_retailers_view")
@Table(name = "retailers")
@TagProductArea(ProductArea.SHIPPING)
class DbTestShippingRetailer internal constructor() :
    DbShippingRetailerBase(),
    DbExposedEntity<TokenType.RETAILER>,
    DbReplicatedEntity<RetailerEvent>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestShippingRetailer>

    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<TokenType.RETAILER>

    @Transient
    override var sourceVersion: Long = 0

    @Column(updatable = true, nullable = false)
    lateinit var name: String

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var country: Country = Country.USA

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var paymentTerm: PaymentTerm = PaymentTerm.UNSPECIFIED

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var brandMarketingEmailsPreference: BrandMarketingEmailsPreference = BrandMarketingEmailsPreference.UNDECIDED

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var membershipEligibility: MembershipEligibility = MembershipEligibility.NOT_ELIGIBLE

    override fun sync(event: RetailerEvent) {
        token = event.token
        name = event.name
        country = event.country
        paymentTerm = event.paymentTerm ?: paymentTerm
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: RetailerEvent) = Unit
}
