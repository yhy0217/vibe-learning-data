package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.OFFER
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.Offer
import com.faire.proto.data.Offer.RetailerOfferName
import com.faire.proto.data.Offer.State
import com.faire.retailers.OfferEvent
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType.STRING
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class OfferId(
    @Column(updatable = false, nullable = false)
    var retailerToken: Token<RETAILER>,

    @Column(updatable = false, nullable = false)
    var token: Token<OFFER>,

    @Transient
    override val id: Id<DbOffer> = Id.of(0),
) : CompositeId<DbOffer>

@YawnEntity
@Entity
@Table(name = "offers")
internal class DbOffer :
    DbReplicatedEntity<OfferEvent>,
    DbCompositeKeyEntity<OfferId, DbOffer> {
    @EmbeddedId
    override lateinit var cid: OfferId

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Enumerated(STRING)
    lateinit var state: State
        protected set

    @Column
    @Enumerated(STRING)
    lateinit var name: RetailerOfferName
        protected set

    @Column
    @Enumerated(STRING)
    var source: Offer.Source? = null
        protected set

    @Column
    var expireAt: DateTime? = null
        protected set

    @Column
    var discountBps: Long? = null
        protected set

    @Column
    var discountBpsCapMinor: Long? = null
        protected set

    @Column
    @SerializeAsJson
    var excludedBrands: List<String> = listOf()
        protected set

    @Column
    lateinit var currency: CurrencyUnit
        protected set

    override fun sync(event: OfferEvent) {
        this.cid = OfferId(event.retailerToken, event.token)
        this.state = event.state
        this.name = event.name
        this.source = event.source
        this.expireAt = event.expireAt
        this.discountBps = event.discountBps
        this.discountBpsCapMinor = event.maxOfferAmountMinor
        this.currency = event.currency
        this.excludedBrands = event.excludedBrands ?: listOf()
    }

    override fun initialize(session: WriteSession, event: OfferEvent) = Unit
}
