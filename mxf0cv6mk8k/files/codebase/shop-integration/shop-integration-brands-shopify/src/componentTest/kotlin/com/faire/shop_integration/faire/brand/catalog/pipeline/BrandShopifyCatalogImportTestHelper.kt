package com.faire.shop_integration.faire.brand.catalog.pipeline

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FAIRE_SYNC_CATALOG_IMPORT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRun
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.load
import com.faire.proto.data.Product
import com.faire.shop_integration.BrandCatalogImport
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState.DRAFT
import com.faire.shop_integration.BrandCatalogImport.ProductSelectionType.ALL_PRODUCTS
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.DbFaireBrandProduct
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOption
import com.faire.shop_integration.faire.brand.TestShopifyProducts
import com.faire.shop_integration.faire.brand.catalog.BrandCatalogImportQueries
import com.faire.shop_integration.faire.brand.catalog.DbBrandCatalogImport
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductDbSeeder
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.product.JobSource
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerConfig
import com.faire.shop_integration.syncpos.shopify.product.ShopifyProductPullerJob
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorManager
import com.faire.syncjobs.timestamp_iterator.TimestampIteratorQueries
import com.faire.test.shop_integration.BrandsPosTester
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val EMPTY_TRANSIENT_JSON = "{}"
private const val LATCH_TIMEOUT_SECONDS = 30L

@Singleton
internal class BrandShopifyCatalogImportTestHelper @Inject constructor(
    private val transactor: Transactor,
    private val clock: TestClock,
    private val progressFactory: DbBrandShopifyCatalogImportProgress.Factory,
    private val faireProductFactory: DbFaireBrandProduct.Factory,
    private val faireProductOptionFactory: DbFaireBrandProductOption.Factory,
    private val posProductOptionFactory: DbPosProductOption.Factory,
    private val posProductDbSeeder: PosProductDbSeeder,
    private val timestampIteratorManager: TimestampIteratorManager,
    private val jobPublisher: TestJobPublisher,
) {
    companion object {
        const val WORKER_DIED = "Worker died before the checkpoint committed"
    }

    fun createImport(
        brandsPosTester: BrandsPosTester,
        request: BrandCatalogImport = TestShopifyProducts.makeBrandCatalogImport(
            productCreationLifecycleState = DRAFT,
            productSelectionType = ALL_PRODUCTS,
        ),
    ): Token<FAIRE_SYNC_CATALOG_IMPORT> {
        return brandsPosTester.createBrandCatalogImport(request).token!!.toToken()
    }

    fun updateImport(
        brandsPosTester: BrandsPosTester,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        update: DbBrandCatalogImport.() -> Unit,
    ) {
        transactor.callPrimary { session ->
            val dbImport = BrandCatalogImportQueries.findByToken(session, brandsPosTester.getBrandLinkId(), importToken)
            dbImport.update()
            session.update(dbImport)
        }
    }

    fun <R> readImport(
        brandsPosTester: BrandsPosTester,
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        read: DbBrandCatalogImport.() -> R,
    ): R {
        return transactor.callPrimaryReadOnly { session ->
            BrandCatalogImportQueries.findByToken(session, brandsPosTester.getBrandLinkId(), importToken).read()
        }
    }

    fun createProgress(
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        update: DbBrandShopifyCatalogImportProgress.() -> Unit = {},
    ) {
        transactor.callPrimary { session ->
            val dbProgress = progressFactory.create(session, importToken)
            dbProgress.update()
            session.update(dbProgress)
        }
    }

    fun updateProgress(
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        update: DbBrandShopifyCatalogImportProgress.() -> Unit,
    ) {
        transactor.callPrimary { session ->
            val dbProgress = BrandShopifyCatalogImportProgressQueries.singleOrNullByImportToken(session, importToken)!!
            dbProgress.update()
            session.update(dbProgress)
        }
    }

    fun <R> readProgress(
        importToken: Token<FAIRE_SYNC_CATALOG_IMPORT>,
        read: DbBrandShopifyCatalogImportProgress.() -> R,
    ): R {
        return transactor.callPrimaryReadOnly { session ->
            BrandShopifyCatalogImportProgressQueries.singleOrNullByImportToken(session, importToken)!!.read()
        }
    }

    fun storeIteratorNextMinTime(brandsPosTester: BrandsPosTester): Instant? {
        return transactor.callPrimaryReadOnly { session ->
            TimestampIteratorQueries.nextMinTimeByIdentifierTokenAndName(
                session = session,
                token = brandsPosTester.posLinkToken!!,
                name = ShopifyProductPullerConfig.uniqueIdentifierName,
            )
        }
    }

    fun moveStoreIteratorTo(brandsPosTester: BrandsPosTester, newestEntityUpdatedAt: Instant) {
        timestampIteratorManager.setForwardWithLag(
            job = ShopifyProductPullerJob(identifierToken = brandsPosTester.posLinkToken!!, source = JobSource.TASK),
            iteratorName = ShopifyProductPullerConfig.uniqueIdentifierName,
            newestEntityUpdatedAt = newestEntityUpdatedAt,
        )
    }

    fun findNonDeletedPosProductExternalIds(brandsPosTester: BrandsPosTester, externalIds: Collection<String>): List<String> {
        return transactor.callPrimaryReadOnly { session ->
            PosProductQueries.findByExternalIds(
                session = session,
                posLinkId = brandsPosTester.posLinkId!!,
                externalIds = externalIds.toSet(),
                deleted = false,
            ).map { it.external_id }
        }
    }

    fun beforeNextCheckpointPublish(action: () -> Unit) {
        jobPublisher.beforeNextPublish {
            val inCheckpoint = Thread.currentThread().stackTrace.any {
                it.className == BrandShopifyCatalogImportStageTracker::class.java.name && it.methodName == "inStage"
            }
            if (inCheckpoint) action() else beforeNextCheckpointPublish(action)
        }
    }

    fun runRacingDeliveries(deliver: () -> JobRun): RacingDeliveries {
        val firstInCheckpoint = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        beforeNextCheckpointPublish {
            firstInCheckpoint.countDown()
            releaseFirst.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            val firstDelivery = executor.submit<Result<JobRun>> { runCatching(deliver) }
            check(firstInCheckpoint.await(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "The first delivery never reached its checkpoint." }
            val secondDelivery = deliver()
            releaseFirst.countDown()
            return RacingDeliveries(first = firstDelivery.get(LATCH_TIMEOUT_SECONDS, TimeUnit.SECONDS), second = secondDelivery)
        } finally {
            releaseFirst.countDown()
            executor.shutdown()
        }
    }

    fun enableAutomaticProductMatching(brandsPosTester: BrandsPosTester) {
        transactor.callPrimary { session ->
            val dbBrandLink = session.load(brandsPosTester.getBrandLinkId())
            dbBrandLink.enableAutomaticProductMatching()
            session.update(dbBrandLink)
        }
    }

    fun createShopifyProduct(
        brandsPosTester: BrandsPosTester,
        shopifyProductId: String,
        variantSkus: List<String?>,
    ): List<String> {
        val posProductId = posProductDbSeeder.seed(dbPosLinkId = brandsPosTester.posLinkId!!, externalId = shopifyProductId)
        return transactor.callPrimary { session ->
            val dbPosProduct = session.load(posProductId)
            variantSkus.mapIndexed { index, sku ->
                val variantId = "$shopifyProductId$index"
                val dbOption = posProductOptionFactory.createInstance(
                    dbPosLink = dbPosProduct.pos_link,
                    dbPosProduct = dbPosProduct,
                    externalId = variantId,
                    externalUpdatedAt = clock.currentInstant(),
                    transientJson = EMPTY_TRANSIENT_JSON,
                )
                dbOption.sku = sku
                session.save(dbOption)
                variantId
            }
        }
    }

    fun createFaireOptions(brandToken: Token<BRAND>, skus: List<String?>): List<Token<PRODUCT_OPTION>> {
        return transactor.callPrimary { session ->
            val dbProduct = faireProductFactory.create(
                session = session,
                token = Token.generate(),
                brandToken = brandToken,
                name = "Faire product",
                description = null,
                unitMultiplier = null,
                faireCreatedAt = clock.currentInstant(),
                faireUpdatedAt = clock.currentInstant(),
            )
            dbProduct.lifecycle_state2 = Product.LifecycleState.PUBLISHED
            session.update(dbProduct)
            skus.mapIndexed { index, sku ->
                val dbOption = faireProductOptionFactory.create(
                    session = session,
                    dbFaireBrandProduct = dbProduct,
                    token = Token.generate(),
                    name = "Faire option $index",
                    faireCreatedAt = clock.currentInstant(),
                    faireUpdatedAt = clock.currentInstant(),
                )
                dbOption.lifecycle_state2 = Product.LifecycleState.PUBLISHED
                dbOption.sku = sku
                session.update(dbOption)
                dbOption.token
            }
        }
    }

    fun findMatchedPosOptionExternalIdsByFaireOption(
        brandsPosTester: BrandsPosTester,
    ): Map<Token<PRODUCT_OPTION>, String?> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
                addEq(matches.brand_link, brandsPosTester.getBrandLinkId())
                addEq(matches.match_status, MatchStatus.MATCHED)
            }.list().associate { it.faireProductOptionToken to it.pos_product_option?.external_id }
        }
    }
}

internal data class RacingDeliveries(val first: Result<JobRun>, val second: JobRun)
