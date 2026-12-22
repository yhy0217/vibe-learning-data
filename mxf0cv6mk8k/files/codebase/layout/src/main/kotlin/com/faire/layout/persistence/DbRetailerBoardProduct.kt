package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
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
@Table(name = "retailer_board_products")
internal class DbRetailerBoardProduct :
    DbEntity,
    DbCompositeKeyEntity<DbRetailerBoardProduct.RetailerBoardProductId, DbRetailerBoardProduct> {
    @Embeddable
    data class RetailerBoardProductId(
        @Column(nullable = false)
        var retailerBoardToken: Token<RETAILER_BOARD>,

        @Column(name = "retailer_token", updatable = false, nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(nullable = false)
        var productToken: Token<PRODUCT>,
    ) : CompositeId<DbRetailerBoardProduct> {
        override val id: Id<DbRetailerBoardProduct>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerBoardProductId
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    var sourceVersion: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "productToken", referencedColumnName = "token", insertable = false, updatable = false)
    var product: DbProduct? = null

    @Column
    var deleted: Boolean = false

    @Column(name = "created_at", insertable = false, updatable = false, nullable = false)
    lateinit var createdAt: DateTime

    private constructor(
        retailerBoardToken: Token<RETAILER_BOARD>,
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        deleted: Boolean,
        sourceVersion: Long,
    ) : super() {
        cid = RetailerBoardProductId(
            retailerBoardToken = retailerBoardToken,
            retailerToken = retailerToken,
            productToken = productToken,
        )
        this.deleted = deleted
        this.sourceVersion = sourceVersion
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            retailerBoardToken: Token<RETAILER_BOARD>,
            retailerToken: Token<RETAILER>,
            productToken: Token<PRODUCT>,
            deleted: Boolean,
            sourceVersion: Long,
        ): DbRetailerBoardProduct {
            return session.save(
                DbRetailerBoardProduct(
                    retailerBoardToken = retailerBoardToken,
                    retailerToken = retailerToken,
                    productToken = productToken,
                    deleted = deleted,
                    sourceVersion = sourceVersion,
                ),
            )
        }
    }
}
