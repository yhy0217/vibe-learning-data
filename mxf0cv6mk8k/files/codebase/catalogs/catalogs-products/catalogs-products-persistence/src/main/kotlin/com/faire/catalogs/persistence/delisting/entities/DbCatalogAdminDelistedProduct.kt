package com.faire.catalogs.persistence.delisting.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_DELISTING_REPORTING_PARTY
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.products.AdminDelistedProductEvent
import com.faire.proto.product_delisting.DelistedProduct
import com.faire.proto.product_delisting.ProductWithDelistingMetadata
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "admin_delisted_products")
@TagProductArea(ProductArea.PRODUCT_DELISTING)
class DbCatalogAdminDelistedProduct :
    DbTimestampedEntity(),
    DbReplicatedEntity<AdminDelistedProductEvent>,
    Wireable<ProductWithDelistingMetadata> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogAdminDelistedProduct>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    var product: DbCatalogProduct? = null
        protected set

    @Column
    lateinit var delistedAt: DateTime
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.FULL)
    @Column
    var relistedAt: DateTime? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var delistReason: DelistedProduct.Reason
        protected set

    @Column
    var delistComment: String? = null
        protected set

    @Column
    var relistComment: String? = null
        protected set

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var delistedByUserToken: Token<USER>
        protected set

    @Column(insertable = true, updatable = true, nullable = true)
    var relistedByUserToken: Token<USER>? = null
        protected set

    @Column(name = "reporting_party_token")
    var reportingPartyToken: Token<PRODUCT_DELISTING_REPORTING_PARTY>? = null
        protected set

    override fun sync(event: AdminDelistedProductEvent) {
        this.brandToken = event.brandToken
        this.productToken = event.productToken
        this.delistedAt = event.delistedAt
        this.relistedAt = event.relistedAt
        this.delistReason = event.delistReason
        this.delistComment = event.delistComment
        this.relistComment = event.relistComment
        this.delistedByUserToken = event.delistedByUserToken
        this.relistedByUserToken = event.relistedByUserToken
        this.reportingPartyToken = event.reportingPartyToken
    }

    override fun initialize(session: WriteSession, event: AdminDelistedProductEvent) {
        this.id = Id.generate()
    }

    override fun toWire(wireAdapter: WireAdapter): ProductWithDelistingMetadata {
        return ProductWithDelistingMetadata(
            product = product?.let { wireAdapter.toWire(it) },
            reason = delistReason,
        )
    }
}
