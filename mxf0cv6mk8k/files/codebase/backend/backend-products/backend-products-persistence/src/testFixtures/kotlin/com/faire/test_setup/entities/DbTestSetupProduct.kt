package com.faire.test_setup.entities

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient

/**
 * A writeable entity pointing to the products table to allow integration and component tests to set up
 * products for testing purposes.
 */
@YawnEntity
@Entity(name = "test_setup_product")
@Table(name = "products")
@TagProductArea(ProductArea.BRANDS_SERVICE_MIGRATION)
class DbTestSetupProduct :
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductEvent>,
    SerializableForHibernateBugHHH7668 {

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var id: Id<DbTestSetupProduct>

    @Column(nullable = false, updatable = false)
    lateinit var token: Token<PRODUCT>

    @Column(nullable = false, name = "brand_token")
    lateinit var brandToken: Token<BRAND>

    /**
     * Required to satisfy the NOT NULL constraint on products.state (no default).
     */
    @Column(name = "state", nullable = false)
    @Enumerated(EnumType.STRING)
    var state: Product.State = Product.State.FOR_SALE

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var lifecycleState: Product.LifecycleState = Product.LifecycleState.PUBLISHED

    @Column(nullable = true)
    var firstPurchasableAt: DateTime? = null

    @Column(nullable = true)
    lateinit var name: String

    @Column(nullable = true)
    var description: String? = null

    @Transient
    override var sourceVersion: Long = 0

    override fun sync(event: ProductEvent) {
        token = event.token
        brandToken = event.brandToken
        state = event.state
        lifecycleState = event.lifecycleState
        firstPurchasableAt = event.firstPurchasableAt
        name = event.name
        description = event.description
        sourceVersion = event.version
    }

    override fun initialize(session: WriteSession, event: ProductEvent) {
        id = Id.generate()
    }
}
