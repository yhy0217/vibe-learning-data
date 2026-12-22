package com.faire.catalogs.persistence.replicated.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.toId
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.PreorderSyncClassifiedProductOptionEvent
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * Read-only replica of shop-integration's `preorder_sync_classified_product_options`: the Faire product options that
 * Shopify preorder sync classified as preorders. [appliedToFaireProductAt] is null for an option that was classified
 * but never given its preorder fields, such as one of an existing Faire product flagged for the brand to review.
 */
@YawnEntity
@Entity
@Table(name = "preorder_sync_classified_product_options")
@TagProductArea(ProductArea.PREORDERS)
class DbCatalogPreorderSyncClassifiedProductOption :
    DbTimestampedEntity(),
    DbReplicatedEntity<PreorderSyncClassifiedProductOptionEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogPreorderSyncClassifiedProductOption>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(updatable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var status: PreorderClassificationStatus = PreorderClassificationStatus.DETECTED_PREORDER
        protected set

    @Column
    var appliedToFaireProductAt: DateTime? = null
        protected set

    override fun initialize(session: WriteSession, event: PreorderSyncClassifiedProductOptionEvent) {
        id = event.id.toId()
        productToken = event.faireProductToken
        productOptionToken = event.faireProductOptionToken
    }

    override fun sync(event: PreorderSyncClassifiedProductOptionEvent) {
        deleted = event.deleted
        status = event.status ?: if (event.deleted) {
            PreorderClassificationStatus.NOT_DETECTED_PREORDER
        } else {
            PreorderClassificationStatus.DETECTED_PREORDER
        }
        appliedToFaireProductAt = event.appliedToFaireProductAt
    }
}
