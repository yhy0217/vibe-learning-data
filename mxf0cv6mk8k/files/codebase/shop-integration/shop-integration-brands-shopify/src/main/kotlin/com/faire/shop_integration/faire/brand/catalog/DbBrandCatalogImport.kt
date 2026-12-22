package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateTransition.Result
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.BrandCatalogImportState
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType
import com.faire.shop_integration.PriceConversionSetting
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.persistence.DbApiFailure
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.CollectionTable
import javax.persistence.Column
import javax.persistence.ElementCollection
import javax.persistence.Embedded
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@LoggedEntity
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity
@Table(name = "brand_catalog_imports")
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class DbBrandCatalogImport : DbEntity, DbTimestampedEntity(), Wireable<BrandCatalogImport> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbBrandCatalogImport>

    @Column(nullable = false, updatable = false)
    lateinit var token: Token<FAIRE_SYNC_CATALOG_IMPORT>

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var productSelectionType: ProductSelectionType

    @Column(nullable = false)
    @Enumerated(value = EnumType.STRING)
    lateinit var productCreationLifecycleState: ProductCreationLifecycleState

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var brand_link: DbBrandLink

    @Column(nullable = false, updatable = false)
    lateinit var user_token: Token<USER>

    // Do NOT do EAGER fetches. EAGER fetch causes duplicates in SELECT TypedCriteria queries
    // https://gist.github.com/vicly/85d90acfd41b592eabf78ce7a4bcccc9
    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
        name = "brand_catalog_import_product_tags",
        joinColumns = [JoinColumn(name = "brand_catalog_import_id")],
    )
    @Column(name = "tag", nullable = false)
    var product_tags: List<String> = listOf()

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
        name = "brand_catalog_import_pos_product_ids",
        joinColumns = [JoinColumn(name = "brand_catalog_import_id")],
    )
    @Column(name = "external_id", nullable = false)
    var productIds: List<String> = listOf()

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
        name = "brand_catalog_import_pos_product_option_ids",
        joinColumns = [JoinColumn(name = "brand_catalog_import_id")],
    )
    @Column(name = "external_id", nullable = false)
    var productOptionIds: List<String> = listOf()

    @Embedded
    var price_conversion_settings: DbPriceConversionSetting = DbPriceConversionSetting()
        protected set

    @Column(length = 64, nullable = false)
    @Enumerated(EnumType.STRING)
    var state: BrandCatalogImportState = BrandCatalogImportState.CREATED
        protected set(value) {
            val transition = BrandCatalogImportStateMachine.checkTransition(this, value)
            check(transition.result !is Result.Invalid) {
                "Invalid transition for $token $state -> $value"
            }
            field = value
        }

    @Column
    var total_products_count: Long = 0

    @Column
    var validatedProductsCount: Int = 0

    @Column
    var deduplicatedProductsCount: Int = 0

    @Column
    var duplicatedProductsCount: Int = 0

    @Column
    var duplicatedProductVariantsCount: Int = 0

    @Column
    var imported_products_count: Long = 0

    @Column
    var imported_product_variants_count: Int = 0

    @Column
    var failedProductsCount: Int = 0

    @Column
    var failedProductVariantsCount: Int = 0

    @Column
    var default_case_size: Long? = null

    @Column
    var default_min_order_quantity: Long? = null

    @Column
    var default_taxonomy_type_token: Token<TAXONOMY_TYPE>? = null

    @Embedded
    var failure: DbApiFailure? = null

    @Column
    @Version
    var version: Long = 0

    fun markStarted() {
        // clear failure and previous counts.
        failure = null
        total_products_count = 0
        imported_products_count = 0
        state = BrandCatalogImportState.STARTED
    }

    fun markFailed(dbApiFailure: DbApiFailure) {
        failure = dbApiFailure
        state = BrandCatalogImportState.FAILED
    }

    fun markPullingFromShopify() {
        state = BrandCatalogImportState.PULLING_FROM_SHOPIFY
    }

    fun markPulledFromShopify() {
        state = BrandCatalogImportState.PULLED_FROM_SHOPIFY
    }

    fun markPushingToFaire() {
        state = BrandCatalogImportState.PUSHING_TO_FAIRE
    }

    fun markEntityResolution() {
        state = BrandCatalogImportState.ENTITY_RESOLUTION
    }

    fun markSucceeded() {
        state = BrandCatalogImportState.SUCCEEDED
    }

    fun markCancelled() {
        state = BrandCatalogImportState.CANCELLED
    }

    fun markRetry() {
        state = BrandCatalogImportState.RETRY
    }

    fun markExpired() {
        state = BrandCatalogImportState.EXPIRED
    }

    override fun toWire(wireAdapter: WireAdapter): BrandCatalogImport {
        return BrandCatalogImport(
            token = token.id,
            productSelectionType = productSelectionType,
            productCreationLifecycleState = productCreationLifecycleState,
            user_token = user_token.id,
            created_at = createdAt.millis,
            updated_at = updatedAt.millis,
            product_tags = product_tags,
            productIds = productIds,
            productVariantIds = productOptionIds,
            retail_price_conversion_setting = PriceConversionSetting(
                percentage = price_conversion_settings.retail_price_percentage,
            ),
            wholesale_price_conversion_setting = PriceConversionSetting(
                percentage = price_conversion_settings.wholesale_price_percentage,
            ),
            default_case_size = default_case_size,
            defaultMinOrderQuantity = default_min_order_quantity,
            default_taxonomy_type_token = default_taxonomy_type_token?.id,
            state = state,
            // TODO(mgulbronson): Migrate FE to read validatedProductsCount so we can populate this with the correct value
            total_products_count = validatedProductsCount.toLong(),
            validatedProductsCount = validatedProductsCount,
            duplicatedProductsCount = duplicatedProductsCount.toLong(),
            duplicatedProductVariantsCount = duplicatedProductVariantsCount.toLong(),
            imported_products_count = imported_products_count,
            imported_product_variants_count = imported_product_variants_count.toLong(),
            failedProductsCount = failedProductsCount.toLong(),
            failedProductVariantsCount = failedProductVariantsCount.toLong(),
        )
    }

    private fun canTransitionTo(newState: BrandCatalogImportState): Boolean {
        val transition = BrandCatalogImportStateMachine.checkTransition(this, newState)
        return transition.result is Result.Valid
    }

    fun isCancellable(): Boolean {
        return canTransitionTo(BrandCatalogImportState.CANCELLED)
    }

    fun isRetriable(): Boolean {
        return canTransitionTo(BrandCatalogImportState.RETRY)
    }

    fun isExpirable(): Boolean {
        return canTransitionTo(BrandCatalogImportState.EXPIRED)
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            catalogImportRequest: ValidatedCatalogImportRequest,
            userToken: Token<USER>,
        ): DbBrandCatalogImport {
            val dbImport = DbBrandCatalogImport().apply {
                token = Token.generate()
                productSelectionType = catalogImportRequest.baseImportParameters.productSelectionType
                productCreationLifecycleState = catalogImportRequest.baseImportParameters.productCreationLifecycleState
                brand_link = dbBrandLink
                user_token = userToken

                if (catalogImportRequest.baseImportParameters.retailPriceConversionSetting.percentage != null) {
                    price_conversion_settings.retail_price_percentage =
                        catalogImportRequest.baseImportParameters.retailPriceConversionSetting.percentage!!
                }
                if (catalogImportRequest.baseImportParameters.wholesalePriceConversionSetting.percentage != null) {
                    price_conversion_settings.wholesale_price_percentage =
                        catalogImportRequest.baseImportParameters.wholesalePriceConversionSetting.percentage!!
                }

                default_case_size = catalogImportRequest.baseImportParameters.defaultCaseSize
                default_min_order_quantity = catalogImportRequest.baseImportParameters.defaultMinOrderQuantity
                default_taxonomy_type_token = catalogImportRequest.baseImportParameters.defaultTaxonomyTypeToken

                when (catalogImportRequest) {
                    is ValidatedCatalogImportRequest.AllProducts -> Unit
                    is ValidatedCatalogImportRequest.ProductTags -> {
                        product_tags = catalogImportRequest.productTags.distinct()
                    }
                    is ValidatedCatalogImportRequest.ProductIds -> {
                        productIds = catalogImportRequest.productIds.distinct()
                    }
                    is ValidatedCatalogImportRequest.ProductVariantIds -> {
                        productOptionIds = catalogImportRequest.productVariantIds.distinct()
                    }
                }
            }

            session.save(dbImport)
            return dbImport
        }
    }
}
