package com.faire.layout.persistence

import com.faire.brand.relationships.BrandRelationshipEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.session.SessionToken
import com.faire.layout.persistence.DbBrandRelationship.BrandRelationshipId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationshipActivity
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_relationships")
internal class DbBrandRelationship :
    DbReplicatedEntity<BrandRelationshipEvent>,
    DbCompositeKeyEntity<BrandRelationshipId, DbBrandRelationship> {
    @Embeddable
    data class BrandRelationshipId(
        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<BRAND>,

        @Column(name = "reason", updatable = false, nullable = false)
        @Enumerated(EnumType.STRING)
        var reason: BrandRelationship.Reason,
    ) : CompositeId<DbBrandRelationship> {
        override val id: Id<DbBrandRelationship>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandRelationshipId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var refreshedAt: DateTime

    @Column
    var expiresAt: DateTime? = null

    @Column
    var confirmedAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var confirmationReason: BrandRelationship.ConfirmationReason? = null
        protected set

    @Column
    var deleted: Boolean = false

    @Column
    @Enumerated(EnumType.STRING)
    var sourceBrandRelationshipActivityType: BrandRelationshipActivity.Type? = null

    @Column
    var userSessionToken: SessionToken? = null

    override fun sync(event: BrandRelationshipEvent) {
        refreshedAt = event.refreshedAt
        expiresAt = event.expiresAt
        confirmedAt = event.confirmedAt
        confirmationReason = event.confirmationReason
        deleted = event.deleted
        sourceBrandRelationshipActivityType = event.sourceBrandRelationshipActivityType
        userSessionToken = event.userSessionToken
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: BrandRelationshipEvent) {
        this.cid = BrandRelationshipId(
            retailerToken = event.retailerToken!!,
            brandToken = event.brandToken,
            reason = event.reason,
        )
    }

    fun toWireCrm(): BrandRelationship {
        return BrandRelationship(
            reason = cid.reason,
            retailerToken = cid.retailerToken.id,
            confirmationReason = confirmationReason,
            brandToken = cid.brandToken.id,
            confirmedAt = confirmedAt?.millis,
            refreshedAt = refreshedAt.millis,
            deleted = deleted,
        )
    }
}
