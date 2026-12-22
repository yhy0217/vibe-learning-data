@file:TagProductArea(ProductArea.BRAND_PRODUCT_TAGS)

package com.faire.catalogs.persistence.entities

import com.faire.catalogs.client.events.BrandProductTagRelationEvent
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTag
import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.accessReplicatedAsNotNull
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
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
    override val id: Id<DbCatalogBrandProductTagRelation> = Id.of(0),
) : CompositeId<DbCatalogBrandProductTagRelation>

@YawnEntity
@Entity
@Table(name = "brand_product_tag_relations")
class DbCatalogBrandProductTagRelation :
    DbTimestampedEntity,
    PublishableEntity<BrandProductTagRelationEvent>,
    DbEntity,
    DbCompositeKeyEntity<BrandProductTagRelationJoinId, DbCatalogBrandProductTagRelation> {
    @EmbeddedId
    override lateinit var cid: BrandProductTagRelationJoinId
        protected set

    val productToken: Token<PRODUCT>
        get() = cid.productToken

    val brandProductTagToken: Token<BRAND_PRODUCT_TAG>
        get() = cid.brandProductTagToken

    @Column
    @Version
    override var version: Long = 0

    @Column(name = "source_version")
    var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @NotFound(action = NotFoundAction.IGNORE)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
        nullable = true,
    )
    var product: DbCatalogProduct? = null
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
    var brandProductTag: DbCatalogBrandProductTag? = null
        protected set

    val brandToken: Token<BRAND>
        get() = brandProductTag.accessReplicatedAsNotNull().brandToken

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.PRODUCT_TAGS)
    @Column
    var deleted: Boolean = false

    private constructor(productToken: Token<PRODUCT>, dbBrandProductTag: DbCatalogBrandProductTag) : super() {
        this.cid = BrandProductTagRelationJoinId(productToken, dbBrandProductTag.token)
        this.brandProductTag = dbBrandProductTag
    }

    fun delete() {
        deleted = true
    }

    fun undelete() {
        deleted = false
    }

    override fun getEvent(wireAdapter: WireAdapter): BrandProductTagRelationEvent {
        return BrandProductTagRelationEvent(
            version = version,
            brandToken = brandProductTag!!.brandToken,
            deleted = deleted,
            productToken = productToken,
            brandProductTagToken = brandProductTagToken,
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            dbBrandProductTag: DbCatalogBrandProductTag,
        ): DbCatalogBrandProductTagRelation {
            return session.save(DbCatalogBrandProductTagRelation(productToken, dbBrandProductTag))
        }
    }
}
