package com.faire.layout.persistence

import com.faire.brands.BrandSubdomainEvent
import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbBrandSubdomain.BrandSubdomainId
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "brand_subdomains")
@TagProductArea(ProductArea.BRAND_ACCOUNT_SETTINGS)
internal class DbBrandSubdomain internal constructor() :
    DbCompositeKeyEntity<BrandSubdomainId, DbBrandSubdomain>,
    DbReplicatedEntity<BrandSubdomainEvent> {
    @Embeddable
    data class BrandSubdomainId(
        @Column(name = "brand_token", updatable = false, nullable = false)
        var brandToken: Token<TokenType.BRAND>,

        @Column(name = "subdomain", updatable = false, nullable = false)
        var subdomain: String,
    ) : CompositeId<DbBrandSubdomain> {
        override val id: Id<DbBrandSubdomain>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: BrandSubdomainId
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "brand_token", referencedColumnName = "token", insertable = false, updatable = false)
    var brand: DbBrand? = null

    override fun initialize(session: WriteSession, event: BrandSubdomainEvent) {
        this.cid = BrandSubdomainId(
            brandToken = event.brandToken,
            subdomain = event.subdomain,
        )
    }

    override fun sync(event: BrandSubdomainEvent) {
        deleted = event.deleted
        sourceVersion = event.version
    }
}
