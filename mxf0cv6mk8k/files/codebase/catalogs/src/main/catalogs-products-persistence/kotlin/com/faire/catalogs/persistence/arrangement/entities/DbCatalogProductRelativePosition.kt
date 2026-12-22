package com.faire.catalogs.persistence.arrangement.entities

import com.faire.catalogs.persistence.search.RecomputeBrandProductSearchIndexOnUpdate
import com.faire.catalogs.products.search.indexer.IndexUpdateRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.products.ProductRelativePositionEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_relative_positions")
@TagProductArea(ProductArea.CUSTOM_ARRANGEMENT)
class DbCatalogProductRelativePosition :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductRelativePositionEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductRelativePosition>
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

    @Column
    @RecomputeBrandProductSearchIndexOnUpdate(IndexUpdateRequest.UpdateScope.RELATIVE_POSITION)
    var makerRelativePosition: Long = 0
        protected set

    override fun initialize(session: WriteSession, event: ProductRelativePositionEvent) {
        this.id = Id.generate()
    }

    override fun sync(event: ProductRelativePositionEvent) {
        this.brandToken = event.brandToken
        this.productToken = event.productToken
        this.makerRelativePosition = event.makerRelativePosition
    }
}
