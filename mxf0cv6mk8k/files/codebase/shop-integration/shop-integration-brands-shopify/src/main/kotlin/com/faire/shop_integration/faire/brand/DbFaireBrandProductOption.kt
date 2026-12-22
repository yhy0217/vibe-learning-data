package com.faire.shop_integration.faire.brand

import com.faire.catalogs.products.ProductOptionEvent
import com.faire.changetracking.PropertyChange
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.trimToNull
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.MigratingId
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.Product
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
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
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_SETUP)

@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity
@YawnEntity
@Table(name = "faire_brand_product_options")
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "FD-328020",
    exceptionReason = """
        Temporary exemption while legacy shop-integration flows still directly write this replicated
        entity outside event consumers. Remove after migrating those writes.
        """,
)
internal class DbFaireBrandProductOption :
    DbExposedEntity<PRODUCT_OPTION>,
    DbEntity,
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductOptionEvent>,
    SerializableForHibernateBugHHH7668 {

    @MigratingId
    @Column
    override lateinit var id: Id<DbFaireBrandProductOption>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_token",
        referencedColumnName = "token",
        nullable = false,
        insertable = false,
        updatable = false,
    )
    lateinit var product: DbFaireBrandProduct
        protected set

    @Column(name = "product_id", insertable = true, updatable = false, nullable = false)
    lateinit var productId: Id<DbFaireBrandProduct>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<PRODUCT_OPTION>
        protected set

    @Column
    @Version
    var version: Long = 0

    // This is set to the source version of the associated product_options entity in the source of truth service.
    @Column
    override var sourceVersion: Long = 0

    @Column(name = "product_token", insertable = true, nullable = false, updatable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    lateinit var name: String
        protected set

    fun updateName(name: String): PropertyChange {
        val truncatedName = maybeTruncateName(name)
        val oldName = this.name
        if (oldName != truncatedName) {
            this.name = truncatedName
            return PropertyChange.Scalar(this::name, oldName, truncatedName)
        }
        return PropertyChange.Unchanged(this::name)
    }

    @Column
    var display_image_url: String? = null

    @Column
    var sku: String? = null

    // This is a V2 of the lifecycle_state field, which was removed from this entity. We should eventually rename this to
    // lifecycle_state
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var lifecycle_state2: Product.LifecycleState = Product.LifecycleState.DRAFT

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productOption")
    private val pricesIncludingDeleted = setOf<DbFaireBrandProductOptionPrice>()

    val prices: List<DbFaireBrandProductOptionPrice>
        get() = pricesIncludingDeleted.filter { !it.deleted }

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "productOption")
    val variations = setOf<DbFaireBrandProductOptionVariation>()

    @Column
    lateinit var faire_created_at: Instant

    @Column
    lateinit var faire_updated_at: Instant

    @OneToMany(fetch = FetchType.LAZY)
    @JoinColumn(name = "faire_product_option_token", referencedColumnName = "token")
    val matches: Set<DbBrandProductOptionMatch> = setOf()

    override fun initialize(session: WriteSession, event: ProductOptionEvent) {
        id = Id.generate()
        product = checkNotNull(FaireBrandProductQueries.findByTokenOrNull(session, event.productToken)) {
            "Parent product ${event.productToken} not found for product option ${event.token}"
        }
        val createdAt = event.extraDataForCatalogSync?.createdAt
        if (createdAt != null) {
            faire_created_at = Instant.ofEpochMilli(createdAt.millis)
            faire_updated_at = Instant.ofEpochMilli(createdAt.millis)
        }
        productId = product.id
    }

    override fun sync(event: ProductOptionEvent) {
        token = event.token
        name = maybeTruncateName(event.name)
        lifecycle_state2 = event.lifecycleState
        sku = event.brandCode?.trimToNull()
        display_image_url = event.bestImage?.url
        productToken = event.productToken
    }

    override fun syncChildEntities(session: WriteSession, event: ProductOptionEvent) {
        // syncPrices is disabled because ProductOptionEventConsumer already writes to
        // faire_brand_product_option_prices via FaireBrandProductOptionPriceSynchronizer,
        // and running both causes contention.
        // DbFaireBrandProductOptionPrice.syncPrices(session, token, event)
        syncVariations(session, event)
    }

    private fun syncVariations(session: WriteSession, event: ProductOptionEvent) {
        DbEntityCollectionPersistor.updateByUniqueIdentifiers(
            currentDbEntities = variations,
            createsAndUpdates = event.productVariations.mapIndexed { index, variation ->
                Pair(variation, index)
            },
            getUniqueIdentifierFromInput = { (variation, _) -> Pair(variation.name, variation.value) },
            getUniqueIdentifierFromDbEntity = { Pair(it.name, it.value) },
            createDbEntity = { (variation, index) ->
                DbFaireBrandProductOptionVariation.create(
                    session = session,
                    productOption = this,
                    name = variation.name,
                    value = variation.value,
                    productVariationOrder = index,
                )
            },
            updateDbEntity = { dbVariation, (_, index) ->
                dbVariation.productVariationOrder = index
                session.update(dbVariation)
            },
            deleteDbEntity = { dbVariation ->
                session.delete(dbVariation)
            },
            preCreateDbEntities = { session.flush() },
        )
    }

    fun isSoftDeleted(): Boolean {
        return lifecycle_state2 == Product.LifecycleState.SOFT_DELETED
    }

    private fun maybeTruncateName(name: String): String {
        if (name.length <= MAX_NAME_LENGTH) return name
        val truncatedName = name.take(MAX_NAME_LENGTH)
        logger.warn("Truncating Faire product option name to $truncatedName. Original name: $name")
        return truncatedName
    }

    companion object {
        const val MAX_NAME_LENGTH = 255
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            dbFaireBrandProduct: DbFaireBrandProduct,
            token: Token<PRODUCT_OPTION>,
            name: String, // TODO (Raf): replace this with variations
            faireCreatedAt: Instant,
            faireUpdatedAt: Instant,
        ): DbFaireBrandProductOption {
            val dbFaireBrandProductOption = DbFaireBrandProductOption().apply {
                this.id = Id.generate()
                this.product = dbFaireBrandProduct
                this.productId = dbFaireBrandProduct.id
                this.productToken = dbFaireBrandProduct.token
                this.token = token
                this.name = maybeTruncateName(name)
                this.faire_created_at = faireCreatedAt
                this.faire_updated_at = faireUpdatedAt
            }
            return session.save(dbFaireBrandProductOption)
        }
    }
}
