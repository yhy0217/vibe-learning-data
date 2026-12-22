package com.faire.pos

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_POS_RETAILER_LINK
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.pos.DbRetailerPosProductOptionMatch.RetailerPosProductOptionMatchId
import com.faire.shop_integration.ProductOptionMatchEvent
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@Entity
@YawnEntity
@Table(name = "retailer_pos_product_option_matches")
internal class DbRetailerPosProductOptionMatch :
    DbReplicatedEntity<ProductOptionMatchEvent>,
    DbTimestampedEntity(),
    DbCompositeKeyEntity<RetailerPosProductOptionMatchId, DbRetailerPosProductOptionMatch> {

    @Embeddable
    data class RetailerPosProductOptionMatchId(
        @Column(nullable = false, updatable = false)
        var retailerToken: Token<RETAILER>,

        @Column(nullable = false, updatable = false)
        var retailerPosLinkToken: Token<RETAILER_POS_RETAILER_LINK>,

        @Column(nullable = false, updatable = false)
        var productToken: Token<PRODUCT>,

        @Column(nullable = false, updatable = false)
        var productOptionToken: Token<PRODUCT_OPTION>,
    ) : CompositeId<DbRetailerPosProductOptionMatch> {
        override val id: Id<DbRetailerPosProductOptionMatch>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerPosProductOptionMatchId
        protected set

    @Column(nullable = false)
    @Version
    var version: Long = 0

    @Column(nullable = false)
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var linkStatus: ProductOptionMatchEvent.LinkStatus
        protected set

    override fun sync(event: ProductOptionMatchEvent) {
        linkStatus = event.linkStatus
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductOptionMatchEvent) {
        cid = RetailerPosProductOptionMatchId(
            retailerToken = event.retailerToken,
            retailerPosLinkToken = event.retailerPosLinkToken,
            productToken = event.productToken,
            productOptionToken = event.productOptionToken,
        )
    }
}
