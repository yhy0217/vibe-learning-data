package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ACCOUNT
import com.faire.core.event.DbReplicatedEntity
import com.faire.leads.BrandAccountEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_accounts")
internal class DbBrandAccount :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_ACCOUNT>,
    DbReplicatedEntity<BrandAccountEvent>,
    SerializableForHibernateBugHHH7668 {
    override val id: Id<DbBrandAccount>
        get() = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_ACCOUNT>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var brandToken: Token<BRAND>? = null

    @Column
    var estimatedSkuCount: Long? = null

    @Column
    var featuredNewArrivalsStartAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var fdAdoptionExperience: FaireDirectAdoptionExperience.Experience? = null

    @Column
    var fdAdoptionIncentiveCompletedAt: DateTime? = null

    override fun sync(event: BrandAccountEvent) {
        brandToken = event.brandToken
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        estimatedSkuCount = event.estimatedSkuCount
        featuredNewArrivalsStartAt = event.featuredNewArrivalsStartAt
        fdAdoptionExperience = event.fdAdoptionExperience
        fdAdoptionIncentiveCompletedAt = event.fdAdoptionIncentiveCompletedAt
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandAccountEvent) {
        token = event.token
    }
}
