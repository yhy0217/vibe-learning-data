package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toCurrencyUnit
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.exclusivity.BrandExclusivityMinimumEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ExclusivityMinimum
import com.faire.proto.data.FaireMoney
import com.faire.yawn.YawnEntity
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_exclusivity_minimums")
@TagProductArea(ProductArea.EXCLUSIVITY)
internal class DbBrandExclusivityMinimum :
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<BrandExclusivityMinimumEvent>,
    Wireable<ExclusivityMinimum> {

    @Transient
    override val id: Id<DbBrandExclusivityMinimum> = Id.of(0)

    override val token: Token<BRAND>
        get() = brandToken

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var amountMinor: Long? = null
        protected set

    @Column
    var currency: CurrencyUnit? = null
        protected set

    @Column
    var brandExclusivityEnabled: Boolean = false
        protected set

    @Column
    var globalExclusivityThresholdEnabled: Boolean = false
        protected set

    @Column
    var exclusivityRequestsEnabled: Boolean = false
        protected set

    @Column
    var latestExclusivityOptInAt: DateTime? = null
        protected set

    @Column
    var deletedAt: DateTime? = null
        protected set

    private val exclusivityMinimum: FaireMoney?
        get() = if (currency != null && amountMinor != null) {
            moneyOf(amountMinor!!, currency!!)
        } else {
            null
        }

    override fun initialize(session: WriteSession, event: BrandExclusivityMinimumEvent) {
        this.brandToken = event.brandToken
    }

    override fun sync(event: BrandExclusivityMinimumEvent) {
        amountMinor = event.amountMinor
        currency = event.currency?.toCurrencyUnit()
        brandExclusivityEnabled = event.brandExclusivityEnabled
        globalExclusivityThresholdEnabled = event.globalExclusivityThresholdEnabled
        exclusivityRequestsEnabled = event.exclusivityRequestsEnabled
        latestExclusivityOptInAt = event.latestExclusivityOptInAt
        deletedAt = event.deletedAt
        sourceVersion = event.version
    }

    override fun toWire(wireAdapter: WireAdapter): ExclusivityMinimum {
        return ExclusivityMinimum(
            brandToken = brandToken.id,
            minimum = exclusivityMinimum,
            brandExclusivityEnabled = brandExclusivityEnabled,
            globalExclusivityThresholdEnabled = globalExclusivityThresholdEnabled,
            exclusivityRequestsEnabled = exclusivityRequestsEnabled,
        )
    }
}
