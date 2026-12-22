package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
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
@Table(name = "retailer_saved_products")
internal class DbRetailerSavedProduct :
    DbEntity,
    DbCompositeKeyEntity<DbRetailerSavedProduct.RetailerSavedProductId, DbRetailerSavedProduct> {
    @Embeddable
    data class RetailerSavedProductId(
        @Column(name = "retailer_token", nullable = false)
        var retailerToken: Token<RETAILER>,

        @Column(nullable = false)
        var productToken: Token<PRODUCT>,
    ) : CompositeId<DbRetailerSavedProduct> {
        override val id: Id<DbRetailerSavedProduct>
            get() = Id.of(0)
    }

    @EmbeddedId
    override lateinit var cid: RetailerSavedProductId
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
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        deleted: Boolean,
        sourceVersion: Long,
    ) : super() {
        cid = RetailerSavedProductId(
            retailerToken = retailerToken,
            productToken = productToken,
        )
        this.deleted = deleted
        this.sourceVersion = sourceVersion
    }

    internal object Factory {
        fun create(
            session: WriteSession,
            retailerToken: Token<RETAILER>,
            productToken: Token<PRODUCT>,
            deleted: Boolean,
            sourceVersion: Long,
        ): DbRetailerSavedProduct {
            return session.save(
                DbRetailerSavedProduct(
                    retailerToken = retailerToken,
                    productToken = productToken,
                    deleted = deleted,
                    sourceVersion = sourceVersion,
                ),
            )
        }
    }
}
