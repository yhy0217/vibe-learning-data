package com.faire.catalogs.persistence.replicated.entities

import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest.UpdateScope
import com.faire.common.Token
import com.faire.common.TokenType.INTERNAL_PRODUCT_REVIEW
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.events.InternalProductReviewEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.InternalProductReview
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "internal_product_reviews")
class DbCatalogInternalProductReview :
    DbTimestampedEntity(),
    DbReplicatedEntity<InternalProductReviewEvent>,
    DbExposedEntity<INTERNAL_PRODUCT_REVIEW>,
    Wireable<InternalProductReview> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogInternalProductReview>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    override lateinit var token: Token<INTERNAL_PRODUCT_REVIEW>
        protected set

    @Column(name = "product_token", updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.IS_SEARCHABLE)
    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: InternalProductReview.State
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.IS_SEARCHABLE)
    @Column
    @Enumerated(EnumType.STRING)
    var resolutionAction: InternalProductReview.ResolutionAction? = null
        protected set

    @RecomputeBrandProductSearchIndexOnUpdate(UpdateScope.IS_SEARCHABLE)
    @Column
    var deleted: Boolean = false
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var productLifecycleStateBeforeRejection: Product.LifecycleState? = null
        protected set

    override fun sync(event: InternalProductReviewEvent) {
        token = event.token
        productToken = event.productToken
        state = event.state
        resolutionAction = event.resolutionAction
        deleted = event.deleted
        productLifecycleStateBeforeRejection = event.productLifecycleStateBeforeRejection
    }

    override fun initialize(session: WriteSession, event: InternalProductReviewEvent) {
        id = Id.generate()
    }

    override fun toWire(wireAdapter: WireAdapter): InternalProductReview {
        return InternalProductReview(
            token = token.id,
            productToken = productToken.id,
            state = state,
            resolutionAction = resolutionAction,
        )
    }
}
