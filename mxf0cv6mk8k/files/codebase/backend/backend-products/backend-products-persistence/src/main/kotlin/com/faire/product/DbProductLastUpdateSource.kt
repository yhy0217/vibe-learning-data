// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "product_last_update_sources")
@Table(name = "product_last_update_sources")
class DbProductLastUpdateSource : DbEntity, DbTimestampedEntity {
    internal constructor(
        productToken: Token<PRODUCT>,
        updatedBy: Token<USER>?,
        updatedProductVersion: Long,
        updatedWith: Product.CreatedWith,
        productUpdatedAt: DateTime,
    ) : super() {
        this.productToken = productToken
        this.updatedBy = updatedBy
        this.updatedProductVersion = updatedProductVersion
        this.updatedWith = updatedWith
        this.productUpdatedAt = productUpdatedAt
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbProductLastUpdateSource>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    var updatedBy: Token<USER>? = null
        protected set

    @Column(nullable = false)
    var updatedProductVersion: Long = 0
        protected set

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var updatedWith: Product.CreatedWith
        protected set

    @Column(nullable = false)
    lateinit var productUpdatedAt: DateTime
        protected set

    fun update(
        lastUpdatedBy: Token<USER>?,
        lastUpdatedProductVersion: Long,
        lastUpdatedWith: Product.CreatedWith,
        productLastUpdatedAt: DateTime,
    ) {
        this.updatedBy = lastUpdatedBy
        this.updatedProductVersion = lastUpdatedProductVersion
        this.updatedWith = lastUpdatedWith
        this.productUpdatedAt = productLastUpdatedAt
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            updatedBy: Token<USER>?,
            updatedProductVersion: Long,
            updatedWith: Product.CreatedWith,
            productUpdatedAt: DateTime,
        ): DbProductLastUpdateSource {
            return session.save(
                DbProductLastUpdateSource(
                    productToken = productToken,
                    updatedBy = updatedBy,
                    updatedProductVersion = updatedProductVersion,
                    updatedWith = updatedWith,
                    productUpdatedAt = productUpdatedAt,
                ),
            )
        }
    }
}
