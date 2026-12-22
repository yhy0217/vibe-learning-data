// WARN: backend-product-owners guarded — core product entity. Treat as read-only:
// change fields only to add replication fields from the source of truth. New product
// entities belong in `catalogs` unless purely retailer-only; product modeling
// otherwise lives in `catalogs`, not `backend`.

package com.faire.product

import com.faire.catalogs.products.ProductOrderabilityCountsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.addIfNotNull
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ChildEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
@Entity(name = "product_orderability_counts")
@Table(name = "product_orderability_counts")
class DbBackendProductOrderabilityCounts() :
    DbTimestampedEntity(),
    ChildEntity,
    DbReplicatedEntity<ProductOrderabilityCountsEvent>,
    Wireable<ProductOrderabilityCounts> {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBackendProductOrderabilityCounts>
        protected set

    @Column
    @Version
    var version: Long = 0L
        protected set

    @Column
    override var sourceVersion: Long = 0L

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "product_token",
        insertable = false,
        updatable = false,
    )
    private val products: MutableList<DbBackendProduct> = mutableListOf()

    @Column(name = "brand_token", insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "product_token", insertable = true, updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    var preorderableOptionsCount: Long = 0L
        protected set

    @Column
    var immediatelyOrderableOptionsCount: Long = 0L
        protected set

    val isOnlyPreorders: Boolean
        get() = preorderableOptionsCount != 0L && immediatelyOrderableOptionsCount == 0L

    val hasImmediateOptions: Boolean
        get() = immediatelyOrderableOptionsCount != 0L

    override fun parentEntities(): List<DbEntity>? = products

    override fun sync(event: ProductOrderabilityCountsEvent) {
        sourceVersion = event.version
        brandToken = event.brandToken
        productToken = event.productToken
        preorderableOptionsCount = event.preorderableOptionsCount
        immediatelyOrderableOptionsCount = event.immediatelyOrderableOptionsCount
    }

    override fun syncChildEntities(session: WriteSession, event: ProductOrderabilityCountsEvent) {
        super.syncChildEntities(session, event)

        // appease the update parent entities change listener which is invoked before hibernate flush/refresh populates it.
        if (products.isEmpty()) {
            products.addIfNotNull(ProductQueries.findByTokenOrNull(session, productToken))
        }
    }

    override fun initialize(session: WriteSession, event: ProductOrderabilityCountsEvent) = Unit

    override fun toWire(wireAdapter: WireAdapter): ProductOrderabilityCounts {
        wireAdapter.validateContext()

        return ProductOrderabilityCounts(
            preorderableOptionsCount = preorderableOptionsCount,
            immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
        )
    }

    internal constructor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        preorderableOptionsCount: Long,
        immediatelyOrderableOptionsCount: Long,
    ) : this() {
        this.productToken = productToken
        this.brandToken = brandToken
        this.preorderableOptionsCount = preorderableOptionsCount
        this.immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount
    }

    companion object {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            preorderableOptionsCount: Long = 0L,
            immediatelyOrderableOptionsCount: Long = 0L,
        ): DbBackendProductOrderabilityCounts {
            val dbProductOrderabilityCounts = DbBackendProductOrderabilityCounts(
                brandToken = brandToken,
                productToken = productToken,
                preorderableOptionsCount = preorderableOptionsCount,
                immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
            )

            session.save(dbProductOrderabilityCounts)
            return dbProductOrderabilityCounts
        }
    }
}
