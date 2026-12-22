package com.faire.catalogs.persistence.replicated.entities

import com.faire.brand.faire_plus.BrandFairePlusDetailsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.FairePlusCoiStatus
import com.faire.proto.data.FairePlusTosStatus
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Replica of the Faire+ inputs owned by the monolith's `brand_faire_plus_details` table. Only the fields needed to
 * resolve a brand's Faire+ status through [com.faire.brand.faire_plus.FairePlusStatusResolver] are replicated.
 */
@TagProductArea(ProductArea.FAIRE_PLUS)
@YawnEntity
@Entity
@IdClass(DbCatalogBrandFairePlusDetails.PrimaryKey::class)
@Table(name = "brand_faire_plus_details")
class DbCatalogBrandFairePlusDetails : DbReplicatedEntity<BrandFairePlusDetailsEvent> {
    // This is a workaround so we can make `brandToken` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbCatalogBrandFairePlusDetails> {
        @Column(name = "brand_token")
        private lateinit var brandToken: Token<BRAND>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Transient
    override val id: Id<DbCatalogBrandFairePlusDetails> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var isMarkedFairePlusInSalesforce: Boolean = false
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var tosStatus: FairePlusTosStatus = FairePlusTosStatus.TOS_NOT_ACCEPTED
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var coiStatus: FairePlusCoiStatus = FairePlusCoiStatus.COI_NOT_UPLOADED
        protected set

    override fun sync(event: BrandFairePlusDetailsEvent) {
        brandToken = event.brandToken
        isMarkedFairePlusInSalesforce = event.isMarkedFairePlusInSalesforce
        tosStatus = event.tosStatus
        coiStatus = event.coiStatus
    }

    override fun initialize(session: WriteSession, event: BrandFairePlusDetailsEvent) = Unit
}
