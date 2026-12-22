package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.products.ProductOrderabilityCountsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.PublishableEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ProductOrderabilityCounts
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_orderability_counts")
class DbCatalogProductOrderabilityCounts() :
    DbTimestampedEntity(),
    PublishableEntity<ProductOrderabilityCountsEvent>,
    Wireable<ProductOrderabilityCounts> {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductOrderabilityCounts>
        protected set

    @Column
    @Version
    override var version: Long = 0L
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "product_token",
        insertable = false,
        updatable = false,
    )
    private val products = mutableListOf<DbCatalogProduct>()

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(name = "product_token", insertable = true, updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    var preorderableOptionsCount: Long = 0L

    @Column
    var immediatelyOrderableOptionsCount: Long = 0L

    val isOnlyPreorders: Boolean
        get() = preorderableOptionsCount != 0L && immediatelyOrderableOptionsCount == 0L

    override fun parentEntities(): List<DbEntity> = products

    override fun getEvent(wireAdapter: WireAdapter): ProductOrderabilityCountsEvent {
        return ProductOrderabilityCountsEvent(
            productToken = productToken,
            preorderableOptionsCount = preorderableOptionsCount,
            immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
            version = version,
            brandToken = brandToken,
        )
    }

    override fun toWire(wireAdapter: WireAdapter): ProductOrderabilityCounts {
        wireAdapter.validateContext()

        return ProductOrderabilityCounts(
            preorderableOptionsCount = preorderableOptionsCount,
            immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
        )
    }

    private constructor(
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        preorderableOptionsCount: Long,
        immediatelyOrderableOptionsCount: Long,
    ) : this() {
        this.id = Id.generate()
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
        ): DbCatalogProductOrderabilityCounts {
            val dbProductOrderabilityCounts = DbCatalogProductOrderabilityCounts(
                productToken = productToken,
                brandToken = brandToken,
                preorderableOptionsCount = preorderableOptionsCount,
                immediatelyOrderableOptionsCount = immediatelyOrderableOptionsCount,
            )
            session.save(dbProductOrderabilityCounts)
            return dbProductOrderabilityCounts
        }
    }
}
