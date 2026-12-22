package com.faire.layout.persistence

import com.faire.catalogs.products.ProductOrderabilityCountsEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_orderability_counts")
internal class DbLayoutProductOrderabilityCounts :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductOrderabilityCountsEvent> {

    @Transient
    override val id: Id<DbLayoutProductOrderabilityCounts> = Id.of(0)

    @javax.persistence.Id
    @Column(name = "product_token", insertable = true, updatable = false, nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0L

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "token",
        referencedColumnName = "product_token",
        insertable = false,
        updatable = false,
    )
    private val products = mutableListOf<DbProduct>()

    @Column(insertable = true, updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var preorderableOptionsCount: Long = 0L

    @Column
    var immediatelyOrderableOptionsCount: Long = 0L

    override fun parentEntities(): List<DbEntity> = products

    override fun getParentEntities(session: ReadSession): List<DbEntity> {
        if (products.isNotEmpty()) return products
        val resolved = ProductsQueries.singleOrNullByTokenForUpdate(session, productToken)
            ?: throw IllegalStateException("Parent DbProduct $productToken not found for DbLayoutProductOrderabilityCounts")
        return listOf(resolved)
    }

    override fun sync(event: ProductOrderabilityCountsEvent) {
        sourceVersion = event.version
        brandToken = event.brandToken
        productToken = event.productToken
        preorderableOptionsCount = event.preorderableOptionsCount
        immediatelyOrderableOptionsCount = event.immediatelyOrderableOptionsCount
    }

    override fun initialize(session: WriteSession, event: ProductOrderabilityCountsEvent) {
        this.productToken = event.productToken
    }
}
