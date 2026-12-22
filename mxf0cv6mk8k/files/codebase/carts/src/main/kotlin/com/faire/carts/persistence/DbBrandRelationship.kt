package com.faire.carts.persistence

import com.faire.brand.relationships.BrandRelationshipEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_RELATIONSHIP
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.BrandRelationship
import com.faire.proto.data.BrandRelationship.Reason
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
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
internal data class BrandRelationshipId(
    @Column(nullable = false, updatable = false)
    var retailerToken: Token<RETAILER>,

    @Column(nullable = false, updatable = false)
    var token: Token<BRAND_RELATIONSHIP>,

    @Transient
    override val id: Id<DbBrandRelationship> = Id.of(0),
) : CompositeId<DbBrandRelationship>

@YawnEntity
@Entity
@Table(name = "brand_relationships")
internal class DbBrandRelationship :
    DbEntity,
    DbReplicatedEntity<BrandRelationshipEvent>,
    DbCompositeKeyEntity<BrandRelationshipId, DbBrandRelationship> {
    @EmbeddedId
    override lateinit var cid: BrandRelationshipId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var reason: Reason
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var confirmationReason: BrandRelationship.ConfirmationReason? = null
        protected set

    @Column
    lateinit var refreshedAt: DateTime

    @Column
    var expiresAt: DateTime? = null
        protected set

    @Column
    var confirmedAt: DateTime? = null
        protected set

    @Column
    var deleted: Boolean = false

    @Column
    @Enumerated(EnumType.STRING)
    var sourceBrandRelationshipActivityType: BrandRelationshipActivity.Type? = null

    @Column
    var emailAddress: String? = null

    @Column
    var emailDomain: String? = null

    override fun sync(event: BrandRelationshipEvent) {
        cid = BrandRelationshipId(
            // Null checked in BrandRelationshipEventConsumer
            retailerToken = event.retailerToken!!,
            token = event.brandRelationshipToken,
        )
        brandToken = event.brandToken
        reason = event.reason
        confirmedAt = event.confirmedAt
        confirmationReason = event.confirmationReason
        refreshedAt = event.refreshedAt
        expiresAt = event.expiresAt
        deleted = event.deleted
        sourceBrandRelationshipActivityType = event.sourceBrandRelationshipActivityType
        emailAddress = event.emailAddress
        emailDomain = event.emailDomain
    }

    override fun initialize(session: WriteSession, event: BrandRelationshipEvent) = Unit
}
