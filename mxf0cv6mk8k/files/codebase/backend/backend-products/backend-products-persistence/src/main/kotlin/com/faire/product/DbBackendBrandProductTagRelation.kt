// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.brand_product_tags.BackendBrandProductTagQueries
import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.product.references.DbProductReference
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@Embeddable
data class BrandProductTagRelationJoinId(
    @Column(name = "product_token")
    var productToken: Token<PRODUCT>,

    @Column(name = "brand_product_tag_token")
    var brandProductTagToken: Token<BRAND_PRODUCT_TAG>,

    @Transient
    override val id: Id<DbBackendBrandProductTagRelation> = Id.of(0),
) : CompositeId<DbBackendBrandProductTagRelation>

@YawnEntity
@Entity
@Table(name = "brand_product_tag_relations")
class DbBackendBrandProductTagRelation internal constructor() :
    DbTimestampedEntity(),
    DbReplicatedEntity<BrandProductTagRelationEvent>,
    DbEntity,
    DbCompositeKeyEntity<BrandProductTagRelationJoinId, DbBackendBrandProductTagRelation> {
    @EmbeddedId
    override lateinit var cid: BrandProductTagRelationJoinId
        protected set

    val productToken: Token<PRODUCT>
        get() = cid.productToken

    val brandProductTagToken: Token<BRAND_PRODUCT_TAG>
        get() = cid.brandProductTagToken

    @Column
    @Version
    var version: Long = 0

    @Column(name = "source_version")
    override var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    var product: DbProductReference? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(
        name = "brand_product_tag_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    var brandProductTag: DbBackendBrandProductTag? = null

    val brandToken: Token<BRAND>
        get() = brandTokenForReplication ?: brandProductTag.accessReplicatedAsNotNull().brandToken

    @Transient
    private var brandTokenForReplication: Token<BRAND>? = null

    @Column
    var deleted: Boolean = false

    override fun sync(event: BrandProductTagRelationEvent) {
        cid = BrandProductTagRelationJoinId(event.productToken, event.brandProductTagToken)
        brandTokenForReplication = event.brandToken
        this.sync(event.version, event.deleted)
    }

    override fun syncChildEntities(session: WriteSession, event: BrandProductTagRelationEvent) {
        super.syncChildEntities(session, event)

        // if we can, we populate the join immediately. If it doesn't exist, that's fine. The join will succeed once the
        // event for the tag arrives.
        if (this.brandProductTag == null) {
            brandProductTag = BackendBrandProductTagQueries.findByTokenOrNull(session, brandProductTagToken)
            if (brandProductTag != null) {
                this.brandProductTag = brandProductTag
            }
        }
    }

    private fun sync(
        sourceVersion: Long,
        deleted: Boolean,
    ) {
        this.sourceVersion = sourceVersion
        this.deleted = deleted
    }

    override fun initialize(session: WriteSession, event: BrandProductTagRelationEvent) = Unit

    protected constructor(
        productToken: Token<PRODUCT>,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
        sourceVersion: Long = 0,
        deleted: Boolean = false,
    ) : this() {
        this.cid = BrandProductTagRelationJoinId(productToken, brandProductTagToken)
        this.sourceVersion = sourceVersion
        this.deleted = deleted
    }
}
