package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ACCOUNT
import com.faire.core.event.DbReplicatedEntity
import com.faire.leads.BrandAccountEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.brand.featured_new_arrivals.FaireDirectAdoptionExperience
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@IdClass(DbBrandAccount.PrimaryKey::class)
@Table(name = "brand_accounts")
internal class DbBrandAccount :
    DbTimestampedEntity(),
    DbExposedEntity<BRAND_ACCOUNT>,
    DbReplicatedEntity<BrandAccountEvent> {
    // This is a workaround so we can make `token` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbBrandAccount> {
        @Column(name = "token")
        private lateinit var token: Token<BRAND_ACCOUNT>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<BRAND_ACCOUNT>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbBrandAccount> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var brandToken: Token<BRAND>? = null

    @Column
    var featuredNewArrivalsStartAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var fdAdoptionExperience: FaireDirectAdoptionExperience.Experience? = null

    @Column
    var fdAdoptionIncentiveCompletedAt: DateTime? = null

    override fun sync(event: BrandAccountEvent) {
        token = event.token
        brandToken = event.brandToken
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        featuredNewArrivalsStartAt = event.featuredNewArrivalsStartAt
        fdAdoptionExperience = event.fdAdoptionExperience
        fdAdoptionIncentiveCompletedAt = event.fdAdoptionIncentiveCompletedAt
    }

    override fun initialize(session: WriteSession, event: BrandAccountEvent) = Unit
}
