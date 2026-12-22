package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.ProductEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.flatMapToSet
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.MigratingId
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@Entity
@YawnEntity
@Table(name = "faire_brand_products")
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "FD-328020",
    exceptionReason = """
        Temporary exemption while legacy shop-integration flows still directly write this replicated
        entity outside event consumers. Remove after migrating those writes.
        """,
)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class DbFaireBrandProduct : DbExposedEntity<PRODUCT>, DbTimestampedEntity(), DbReplicatedEntity<ProductEvent> {

    @MigratingId
    @Column
    override lateinit var id: Id<DbFaireBrandProduct>

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var brand_token: Token<BRAND>

    @Column(nullable = false)
    lateinit var name: String

    @Column
    var display_image_url: String? = null

    @Column
    var description: String? = null

    // This is a V2 of the lifecycle_state field, which was removed from this entity. We should eventually rename this to
    // lifecycle_state
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var lifecycle_state2: Product.LifecycleState = Product.LifecycleState.DRAFT

    @Column
    var unitMultiplier: Long? = null // TODO(Amy): Make this non-nullable

    @OneToMany(fetch = FetchType.LAZY, targetEntity = DbFaireBrandProductOption::class)
    @JoinColumn(name = "product_token", referencedColumnName = "token")
    val options = mutableSetOf<DbFaireBrandProductOption>()

    val undeletedOptions: List<DbFaireBrandProductOption>
        get() = options.filter { it.lifecycle_state2 != Product.LifecycleState.SOFT_DELETED }

    @Column
    lateinit var faire_created_at: Instant

    @Column
    lateinit var faire_updated_at: Instant

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    override fun initialize(session: WriteSession, event: ProductEvent) {
        id = Id.generate()
        faire_created_at = Instant.ofEpochMilli(event.createdAt.millis)
        faire_updated_at = Instant.ofEpochMilli(event.createdAt.millis)
    }

    override fun sync(event: ProductEvent) {
        token = event.token
        brand_token = event.brandToken
        name = event.name
        description = event.description
        display_image_url = event.bestImage?.url
        lifecycle_state2 = event.lifecycleState
        unitMultiplier = event.unitMultiplier
    }

    override fun syncChildEntities(session: WriteSession, event: ProductEvent) = Unit

    val variationNames: Set<String>
        get() {
            return undeletedOptions.flatMapToSet { dbOption ->
                dbOption.variations.map { it.name }
            }
        }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            token: Token<PRODUCT>,
            brandToken: Token<BRAND>,
            name: String,
            description: String?,
            unitMultiplier: Long?,
            faireCreatedAt: Instant,
            faireUpdatedAt: Instant,
        ): DbFaireBrandProduct {
            val dbFaireBrandProduct = DbFaireBrandProduct()
            dbFaireBrandProduct.id = Id.generate()
            dbFaireBrandProduct.token = token
            dbFaireBrandProduct.brand_token = brandToken
            dbFaireBrandProduct.name = name
            dbFaireBrandProduct.description = description
            dbFaireBrandProduct.unitMultiplier = unitMultiplier
            dbFaireBrandProduct.faire_created_at = faireCreatedAt
            dbFaireBrandProduct.faire_updated_at = faireUpdatedAt
            session.save(dbFaireBrandProduct)
            return dbFaireBrandProduct
        }
    }
}
