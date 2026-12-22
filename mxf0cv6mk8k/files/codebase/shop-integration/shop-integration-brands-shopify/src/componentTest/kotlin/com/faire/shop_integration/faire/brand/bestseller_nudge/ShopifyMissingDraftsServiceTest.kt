package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.proto.data.Product
import com.faire.shop_integration.SearchShopifyMissingDraftsResponse
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType.SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP
import com.faire.shop_integration.ShopifyMissingDraftsSummaryResponse
import com.faire.shop_integration.faire.brand.FaireBrandProductQueries
import com.faire.shop_integration.faire.brand.catalog.sync.AutomaticProductOptionMatchingTestHelper
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLinkShopifyPerformanceTrackingSetting
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollection
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollection.Companion.CollectionType
import com.faire.shop_integration.syncpos.shopify.collection.DbShopifyCollectionProductRank
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import com.graphql.client.shopify.generated.enums.CollectionSortOrder
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.Duration
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val RESURFACE_WINDOW: Duration = Duration.standardDays(14)
private const val DEFAULT_PAGE_NUMBER = 1
private const val DEFAULT_PAGE_SIZE = 25

@MiskTest(startService = false)
@TagProductArea(ProductArea.SHOPIFY_BESTSELLER_NUDGE)
internal class ShopifyMissingDraftsServiceTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var optionMatchingTestHelper: AutomaticProductOptionMatchingTestHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifyMissingDraftsService: ShopifyMissingDraftsService

    @Inject
    private lateinit var shopifyCollectionFactory: DbShopifyCollection.Factory

    @Inject
    private lateinit var performanceTrackingSettingFactory: DbBrandLinkShopifyPerformanceTrackingSetting.Factory

    @Inject
    private lateinit var rankFactory: DbShopifyCollectionProductRank.Factory

    private lateinit var brandsPosTester: BrandsPosTester

    @BeforeEach
    fun setup() {
        // With startService = false, Misk's service lifecycle (and thus TestMigratorService) never
        // runs, so the schema must be migrated explicitly before any query touches these tables.
        databaseResetter.resetDatabase()
        brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
    }

    @Test
    fun `excludes dismissed products`() {
        val products = (1..3).map { createMatchedDraftProduct() }
        setupPerformanceCollectionWithRanks(products.associate { it.posExternalId to 0 })
        dismiss(products[0].faireProductToken)

        val response = search()

        assertThat(response.paginationData?.totalResults).isEqualTo(2L)
        assertThat(response.products.map { it.faireProductToken })
            .containsExactlyInAnyOrder(products[1].faireProductToken.id, products[2].faireProductToken.id)
    }

    @Test
    fun `keeps a not-ready-yet dismissal excluded until the resurface window elapses`() {
        val product = createMatchedDraftProduct()
        dismiss(product.faireProductToken)

        clock.advance(RESURFACE_WINDOW.minus(Duration.standardMinutes(1)))

        assertThat(search().products).isEmpty()
    }

    @Test
    fun `resurfaces a not-ready-yet dismissal once the resurface window elapses`() {
        val product = createMatchedDraftProduct()
        dismiss(product.faireProductToken)

        clock.advance(RESURFACE_WINDOW)

        val response = search()
        assertThat(response.paginationData?.totalResults).isEqualTo(1L)
        assertThat(response.products.map { it.faireProductToken })
            .containsExactly(product.faireProductToken.id)
    }

    @Test
    fun `restarts the resurface window when a resurfaced product is dismissed again`() {
        val product = createMatchedDraftProduct()
        dismiss(product.faireProductToken)
        clock.advance(RESURFACE_WINDOW)
        assertThat(search().products).hasSize(1)

        redismiss(product.faireProductToken)
        clock.advance(RESURFACE_WINDOW.minus(Duration.standardMinutes(1)))
        assertThat(search().products).isEmpty()

        clock.advance(Duration.standardMinutes(1))
        assertThat(search().products.map { it.faireProductToken })
            .containsExactly(product.faireProductToken.id)
    }

    @Test
    fun `never resurfaces a delete-draft dismissal`() {
        val product = createMatchedDraftProduct()
        dismiss(product.faireProductToken, actionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE)

        clock.advance(RESURFACE_WINDOW.multipliedBy(10))

        assertThat(search().products).isEmpty()
    }

    @Test
    fun `resurfaces an unpublished-variant cohort product on the same window as a full draft`() {
        val publishedWithUnpublishedOption = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.UNPUBLISHED,
        )
        dismiss(publishedWithUnpublishedOption.faireProductToken)

        clock.advance(RESURFACE_WINDOW.minus(Duration.standardMinutes(1)))
        assertThat(search().products).isEmpty()

        clock.advance(Duration.standardMinutes(1))
        val product = search().products.single()
        assertThat(product.faireProductToken).isEqualTo(publishedWithUnpublishedOption.faireProductToken.id)
        assertThat(product.productIsDraft).isFalse()
        assertThat(product.unpublishedOptionCount).isEqualTo(1)
    }

    @Test
    fun `resurfaces a dismissal recorded before lastDismissedAt existed using createdAt`() {
        val product = createMatchedDraftProduct()
        dismiss(product.faireProductToken)
        clearLastDismissedAtToSimulatePreMigrationRow(product.faireProductToken)

        clock.advance(RESURFACE_WINDOW.minus(Duration.standardMinutes(1)))
        assertThat(search().products).isEmpty()

        clock.advance(Duration.standardMinutes(1))
        assertThat(search().products.map { it.faireProductToken })
            .containsExactly(product.faireProductToken.id)
    }

    @Test
    fun `orders bestsellers first and ranks null last`() {
        val rankZero = createMatchedDraftProduct()
        val rankFive = createMatchedDraftProduct()
        val rankFifty = createMatchedDraftProduct()
        val rankNull = createMatchedDraftProduct()
        setupPerformanceCollectionWithRanks(
            mapOf(
                rankZero.posExternalId to 0,
                rankFive.posExternalId to 5,
                rankFifty.posExternalId to 50,
            ),
        )

        val response = search()

        assertThat(response.products.map { it.faireProductToken }).containsExactly(
            rankZero.faireProductToken.id,
            rankFive.faireProductToken.id,
            rankFifty.faireProductToken.id,
            rankNull.faireProductToken.id,
        )
        assertThat(response.products.map { it.shopifyRank }).containsExactly(0, 5, 50, null)
        assertThat(response.products.map { it.isBestseller }).containsExactly(true, true, false, false)
        assertThat(response.products.map { it.optionCount }).allMatch { it == 1 }
    }

    @Test
    fun `paginates with hasMore`() {
        val products = (1..3).map { createMatchedDraftProduct() }
        setupPerformanceCollectionWithRanks(products.mapIndexed { index, product -> product.posExternalId to index }.toMap())

        val firstPage = search(pageNumber = 1, pageSize = 2)
        assertThat(firstPage.paginationData?.totalResults).isEqualTo(3L)
        assertThat(firstPage.paginationData?.pageCount).isEqualTo(2L)
        assertThat(firstPage.products).hasSize(2)

        val lastPage = search(pageNumber = 2, pageSize = 2)
        assertThat(lastPage.paginationData?.totalResults).isEqualTo(3L)
        assertThat(lastPage.paginationData?.pageCount).isEqualTo(2L)
        assertThat(lastPage.products).hasSize(1)
    }

    @Test
    fun `includes products when either product-level or option-level lifecycle is draft`() {
        val optionOnlyDraft = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.DRAFT,
        )
        val productOnlyDraft = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.DRAFT,
            optionLifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val bothDraft = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.DRAFT,
            optionLifecycleState = Product.LifecycleState.DRAFT,
        )
        createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.PUBLISHED,
        )

        val response = search()

        assertThat(response.paginationData?.totalResults).isEqualTo(3L)
        assertThat(response.products.map { it.faireProductToken }).containsExactlyInAnyOrder(
            optionOnlyDraft.faireProductToken.id,
            productOnlyDraft.faireProductToken.id,
            bothDraft.faireProductToken.id,
        )
    }

    @Test
    fun `surfaces published product with an unpublished option and reports the unpublished count`() {
        val publishedWithDraftOption = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.DRAFT,
        )
        setupPerformanceCollectionWithRanks(mapOf(publishedWithDraftOption.posExternalId to 0))

        val response = search()

        assertThat(response.products.map { it.faireProductToken })
            .containsExactly(publishedWithDraftOption.faireProductToken.id)
        val product = response.products.single()
        assertThat(product.productIsDraft).isFalse()
        assertThat(product.unpublishedOptionCount).isEqualTo(1)
    }

    @Test
    fun `returns empty result when there are no missing drafts`() {
        val response = search()

        assertThat(response.paginationData?.totalResults).isEqualTo(0L)
        assertThat(response.paginationData?.pageCount).isEqualTo(0L)
        assertThat(response.products).isEmpty()
    }

    @Test
    fun `summary returns counts and excludes dismissed products`() {
        val products = (1..5).map { createMatchedDraftProduct() }
        setupPerformanceCollectionWithRanks(
            mapOf(
                products[0].posExternalId to 0,
                products[1].posExternalId to 5,
                products[2].posExternalId to 9,
                products[3].posExternalId to 50,
            ),
        )
        dismiss(products[0].faireProductToken)
        dismiss(products[4].faireProductToken)

        val response = summary()

        assertThat(response.totalProductCount).isEqualTo(3)
        assertThat(response.bestsellerCount).isEqualTo(2)
    }

    @Test
    fun `summary restores counts and thumbnails once a not-ready-yet dismissal resurfaces`() {
        val product = createMatchedDraftProduct()
        setImageUrl(product.faireProductToken, "https://cdn.shopify.com/resurfaced.jpg")
        setupPerformanceCollectionWithRanks(mapOf(product.posExternalId to 0))
        dismiss(product.faireProductToken)

        clock.advance(RESURFACE_WINDOW.minus(Duration.standardMinutes(1)))
        with(summary()) {
            assertThat(totalProductCount).isEqualTo(0)
            assertThat(bestsellerCount).isEqualTo(0)
            assertThat(productThumbnailUrls).isEmpty()
        }

        clock.advance(Duration.standardMinutes(1))
        with(summary()) {
            assertThat(totalProductCount).isEqualTo(1)
            assertThat(bestsellerCount).isEqualTo(1)
            assertThat(productThumbnailUrls).containsExactly("https://cdn.shopify.com/resurfaced.jpg")
        }
    }

    @Test
    fun `summary keeps delete-draft dismissals out of the counts permanently`() {
        val product = createMatchedDraftProduct()
        setupPerformanceCollectionWithRanks(mapOf(product.posExternalId to 0))
        dismiss(product.faireProductToken, actionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_DELETE)

        clock.advance(RESURFACE_WINDOW.multipliedBy(10))

        with(summary()) {
            assertThat(totalProductCount).isEqualTo(0)
            assertThat(bestsellerCount).isEqualTo(0)
            assertThat(productThumbnailUrls).isEmpty()
        }
    }

    @Test
    fun `summary returns zero bestseller count when no products are bestsellers`() {
        val products = (1..2).map { createMatchedDraftProduct() }
        setupPerformanceCollectionWithRanks(mapOf(products[0].posExternalId to 50))

        val response = summary()

        assertThat(response.totalProductCount).isEqualTo(2)
        assertThat(response.bestsellerCount).isEqualTo(0)
    }

    @Test
    fun `summary counts and thumbnails include products when either product-level or option-level lifecycle is draft`() {
        val optionOnlyDraft = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.DRAFT,
        )
        val productOnlyDraft = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.DRAFT,
            optionLifecycleState = Product.LifecycleState.PUBLISHED,
        )
        val bothDraft = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.DRAFT,
            optionLifecycleState = Product.LifecycleState.DRAFT,
        )
        createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.PUBLISHED,
        )
        setImageUrl(optionOnlyDraft.faireProductToken, "https://cdn.shopify.com/option-only.jpg")
        setImageUrl(productOnlyDraft.faireProductToken, "https://cdn.shopify.com/product-only.jpg")
        setImageUrl(bothDraft.faireProductToken, "https://cdn.shopify.com/both.jpg")
        setupPerformanceCollectionWithRanks(
            mapOf(
                optionOnlyDraft.posExternalId to 0,
                productOnlyDraft.posExternalId to 1,
                bothDraft.posExternalId to 2,
            ),
        )

        val response = summary()

        assertThat(response.totalProductCount).isEqualTo(3)
        assertThat(response.bestsellerCount).isEqualTo(3)
        assertThat(response.productThumbnailUrls).containsExactly(
            "https://cdn.shopify.com/option-only.jpg",
            "https://cdn.shopify.com/product-only.jpg",
            "https://cdn.shopify.com/both.jpg",
        )
    }

    @Test
    fun `summary counts published products whose newly imported option is unpublished`() {
        val publishedWithUnpublishedOption = createMatchedDraftProduct(
            productLifecycleState = Product.LifecycleState.PUBLISHED,
            optionLifecycleState = Product.LifecycleState.UNPUBLISHED,
        )
        setupPerformanceCollectionWithRanks(mapOf(publishedWithUnpublishedOption.posExternalId to 0))

        val response = summary()

        assertThat(response.totalProductCount).isEqualTo(1)
        assertThat(response.bestsellerCount).isEqualTo(1)
    }

    @Test
    fun `summary returns zeros and no thumbnails when there are no missing drafts`() {
        val response = summary()

        assertThat(response.totalProductCount).isEqualTo(0)
        assertThat(response.bestsellerCount).isEqualTo(0)
        assertThat(response.productThumbnailUrls).isEmpty()
    }

    @Test
    fun `summary returns up to three thumbnail urls from the top ranked products`() {
        val products = (1..4).map { createMatchedDraftProduct() }
        for ((index, product) in products.withIndex()) {
            setImageUrl(product.faireProductToken, "https://cdn.shopify.com/img-$index.jpg")
        }
        setupPerformanceCollectionWithRanks(
            mapOf(
                products[0].posExternalId to 30,
                products[1].posExternalId to 10,
                products[2].posExternalId to 20,
                products[3].posExternalId to 0,
            ),
        )

        val response = summary()

        assertThat(response.productThumbnailUrls).containsExactly(
            "https://cdn.shopify.com/img-3.jpg",
            "https://cdn.shopify.com/img-1.jpg",
            "https://cdn.shopify.com/img-2.jpg",
        )
    }

    private data class SeededProduct(
        val faireProductToken: Token<PRODUCT>,
        val posExternalId: String,
    )

    private fun createMatchedDraftProduct(
        productLifecycleState: Product.LifecycleState = Product.LifecycleState.DRAFT,
        optionLifecycleState: Product.LifecycleState = Product.LifecycleState.DRAFT,
    ): SeededProduct {
        val pair = optionMatchingTestHelper.seedMatchedProductPair(brandsPosTester)
        val faireProductToken = pair.faireProduct.token!!.toToken<PRODUCT>()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        return transactor.callPrimary { session ->
            session.withoutIndexChecking {
                val dbProduct = FaireBrandProductQueries.findByToken(session, faireProductToken.id)
                dbProduct.lifecycle_state2 = productLifecycleState
                dbProduct.options.forEach { option ->
                    option.lifecycle_state2 = optionLifecycleState
                    session.save(option)
                }
                session.save(dbProduct)
                val match = BrandProductOptionMatchQueries
                    .singleByFaireOptionToken(session, brandLinkId, dbProduct.options.first().token)
                SeededProduct(faireProductToken, match.pos_product_option!!.product.external_id)
            }
        }
    }

    private fun setImageUrl(faireProductToken: Token<PRODUCT>, imageUrl: String) {
        transactor.callPrimary { session ->
            session.withoutIndexChecking {
                val dbProduct = FaireBrandProductQueries.findByToken(session, faireProductToken.id)
                dbProduct.display_image_url = imageUrl
                session.save(dbProduct)
            }
        }
    }

    private fun setupPerformanceCollectionWithRanks(positionByExternalId: Map<String, Int>) {
        transactor.callPrimary { session ->
            val brandLink = BrandLinkQueries.findByToken(session, brandsPosTester.brandLinkToken!!)
            val collection = shopifyCollectionFactory.create(
                session = session,
                collectionType = CollectionType.SMART,
                externalId = "performance-collection-external-id",
                externalUpdatedAt = clock.currentInstant(),
                posLink = brandLink.pos_link,
                sortOrder = CollectionSortOrder.BEST_SELLING,
                title = "Performance Tracking",
            )
            val setting = performanceTrackingSettingFactory.create(
                session = session,
                dbBrandLink = brandLink,
                shareShopifyPerformanceTrackingWithFaire = true,
            )
            setting.shopifyCollection = collection
            session.save(setting)
            for ((externalId, position) in positionByExternalId) {
                rankFactory.create(
                    session = session,
                    // Mirrors production, where ranks are keyed by the raw Shopify GID rather than the parsed numeric id.
                    shopifyProductExternalId = ShopifyGid.toGidString(ShopifyGid.Type.PRODUCT, externalId),
                    collectionId = collection.id,
                    position = position,
                )
            }
        }
    }

    private fun dismiss(
        faireProductToken: Token<PRODUCT>,
        actionType: ShopifyMissingDraftDismissActionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP,
    ) {
        transactor.callPrimary { session ->
            DbBestsellerNudgeMissingDraftDismissal.Factory.create(
                session = session,
                brandToken = brandsPosTester.brandToken,
                faireProductToken = faireProductToken,
                actionType = actionType,
                dismissedAt = clock.currentDateTime(),
            )
        }
    }

    private fun redismiss(faireProductToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dismissal = BestsellerNudgeMissingDraftDismissalQueries
                .singleOrNullByBrandAndProductToken(session, brandsPosTester.brandToken, faireProductToken)!!
            dismissal.recordDismissal(
                actionType = SHOPIFY_MISSING_DRAFT_DISMISS_ACTION_TYPE_KEEP,
                dismissedAt = clock.currentDateTime(),
            )
            session.update(dismissal)
        }
    }

    private fun clearLastDismissedAtToSimulatePreMigrationRow(faireProductToken: Token<PRODUCT>) {
        transactor.callPrimary { session ->
            val dismissal = BestsellerNudgeMissingDraftDismissalQueries
                .singleOrNullByBrandAndProductToken(session, brandsPosTester.brandToken, faireProductToken)!!
            session.hibernateSession()
                .createNativeQuery(
                    "update bestseller_nudge_missing_draft_dismissals SET last_dismissed_at = NULL where id = :id",
                )
                .setParameter("id", dismissal.id.longValue())
                .executeUpdate()
        }
    }

    private fun search(
        pageNumber: Int = DEFAULT_PAGE_NUMBER,
        pageSize: Int = DEFAULT_PAGE_SIZE,
    ): SearchShopifyMissingDraftsResponse {
        return shopifyMissingDraftsService.search(
            brandToken = brandsPosTester.brandToken,
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            brandLinkId = brandsPosTester.getBrandLinkId(),
            nameQuery = null,
            sortBy = null,
            pageNumber = pageNumber,
            pageSize = pageSize,
        )
    }

    private fun summary(): ShopifyMissingDraftsSummaryResponse {
        return shopifyMissingDraftsService.summary(
            brandToken = brandsPosTester.brandToken,
            brandLinkToken = brandsPosTester.brandLinkToken!!,
            brandLinkId = brandsPosTester.getBrandLinkId(),
        )
    }
}
