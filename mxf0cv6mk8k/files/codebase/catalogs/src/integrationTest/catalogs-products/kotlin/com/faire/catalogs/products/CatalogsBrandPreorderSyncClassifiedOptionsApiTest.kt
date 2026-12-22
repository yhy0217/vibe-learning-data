package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.endpoint.GetBrandPreorderSyncClassifiedOptionsAction
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.PaginationData
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.GetBrandPreorderSyncClassifiedOptionsResponse
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.createPreorderSyncClassifiedProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.random.Random

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class CatalogsBrandPreorderSyncClassifiedOptionsApiTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    fun `returns every product with a classified option and its classified options`() {
        val partlyClassified = createProduct()
        classify(partlyClassified, partlyClassified.redOption)

        val finished = createProduct()
        classify(finished, finished.redOption, finished.blueOption)
        makePreorderWithShipDate(finished.redOption)
        makePreorderWithShipDate(finished.blueOption)

        createProduct()

        val noLongerClassified = createProduct()
        classify(noLongerClassified, noLongerClassified.redOption, deleted = true)

        val response = brandUser.getClassifiedOptions()

        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrder(partlyClassified.token, finished.token)
        assertThat(response.products.single { it.token == partlyClassified.token }.options).hasSize(2)
        assertThat(response.classifiedOptionTokens).containsExactlyInAnyOrder(
            partlyClassified.redOption.id,
            finished.redOption.id,
            finished.blueOption.id,
        )
        assertThat(response.paginationData)
            .isEqualTo(PaginationData(pageNumber = 1, pageSize = 20, pageCount = 1, totalResults = 2))
    }

    @Test
    fun `leaves out options detected as preorders that are deleted`() {
        val partlyDeleted = createProduct()
        classify(partlyDeleted, partlyDeleted.redOption, status = PreorderClassificationStatus.DETECTED_PREORDER)
        classify(
            partlyDeleted,
            partlyDeleted.blueOption,
            deleted = true,
            status = PreorderClassificationStatus.DETECTED_PREORDER,
        )
        val deleted = createProduct()
        classify(deleted, deleted.redOption, deleted = true, status = PreorderClassificationStatus.DETECTED_PREORDER)

        val response = brandUser.getClassifiedOptions()

        assertThat(response.products.map { it.token }).containsExactly(partlyDeleted.token)
        assertThat(response.classifiedOptionTokens).containsExactly(partlyDeleted.redOption.id)
    }

    @Test
    fun `returns classified drafts and published products`() {
        val published = createProduct()
        classify(published, published.redOption)

        val draft = createProduct(lifecycleState = DRAFT)
        classify(draft, draft.redOption)

        val response = brandUser.getClassifiedOptions()

        assertThat(response.products.map { it.token }).containsExactlyInAnyOrder(published.token, draft.token)
        assertThat(response.classifiedOptionTokens)
            .containsExactlyInAnyOrder(published.redOption.id, draft.redOption.id)
    }

    @Test
    fun `only returns options classified in the last 7 days`() {
        val stale = createProduct()
        classify(stale, stale.redOption)
        val mixed = createProduct()
        classify(mixed, mixed.redOption)

        clock.advance(8, TimeUnit.DAYS)
        classify(mixed, mixed.blueOption)

        val response = brandUser.getClassifiedOptions()

        assertThat(response.products.map { it.token }).containsExactly(mixed.token)
        assertThat(response.classifiedOptionTokens).containsExactly(mixed.blueOption.id)
    }

    @Test
    fun `only returns options classified after classificationLastUpdatedAt`() {
        val seen = createProduct()
        classify(seen, seen.redOption)
        val mixed = createProduct()
        classify(mixed, mixed.redOption)
        val dismissedAt = clock.currentTimeMillis()

        clock.advance(1, TimeUnit.HOURS)
        classify(mixed, mixed.blueOption)
        val unseen = createProduct(lifecycleState = DRAFT)
        classify(unseen, unseen.redOption)

        val response = brandUser.getClassifiedOptions(classificationLastUpdatedAt = dismissedAt)

        assertThat(response.products.map { it.token }).containsExactlyInAnyOrder(mixed.token, unseen.token)
        assertThat(response.classifiedOptionTokens)
            .containsExactlyInAnyOrder(mixed.blueOption.id, unseen.redOption.id)
        assertThat(brandUser.getClassifiedOptions().products).hasSize(3)
    }

    @Test
    fun `rejects a classificationLastUpdatedAt that is not epoch milliseconds`() {
        assertThatThrownBy {
            brandUser.getClassifiedOptions(classificationLastUpdatedAt = -1)
        }.isBadRequest("classificationLastUpdatedAt must be epoch milliseconds")
        assertThatThrownBy {
            brandUser.getClassifiedOptions(classificationLastUpdatedAt = Long.MAX_VALUE)
        }.isBadRequest("classificationLastUpdatedAt must be epoch milliseconds")
    }

    @Test
    fun `does not return another brand's products`() {
        val otherBrandProduct = createProduct(brandBuilderProvider.get().build())
        classify(otherBrandProduct, otherBrandProduct.redOption)

        val response = brandUser.getClassifiedOptions()

        assertThat(response.products).isEmpty()
        assertThat(response.classifiedOptionTokens).isEmpty()
    }

    @Test
    fun `pages products oldest first`() {
        val products = (1..3).map {
            clock.advance(1, TimeUnit.MINUTES)
            val product = createProduct()
            classify(product, product.redOption)
            product
        }
        val firstPage = brandUser.getClassifiedOptions(pageNumber = 1, pageSize = 2)
        val secondPage = brandUser.getClassifiedOptions(pageNumber = 2, pageSize = 2)

        assertThat(firstPage.products.map { it.token }).containsExactly(products[0].token, products[1].token)
        assertThat(firstPage.classifiedOptionTokens)
            .containsExactlyInAnyOrder(products[0].redOption.id, products[1].redOption.id)
        assertThat(firstPage.paginationData)
            .isEqualTo(PaginationData(pageNumber = 1, pageSize = 2, pageCount = 2, totalResults = 3))
        assertThat(secondPage.products.map { it.token }).containsExactly(products[2].token)
        assertThat(secondPage.classifiedOptionTokens).containsExactly(products[2].redOption.id)
        assertThat(secondPage.paginationData)
            .isEqualTo(PaginationData(pageNumber = 2, pageSize = 2, pageCount = 2, totalResults = 3))
    }

    @Test
    fun `pages drafts before published products, oldest first within each`() {
        val olderPublished = createClassifiedProductAfterOneMinute(PUBLISHED)
        val olderDraft = createClassifiedProductAfterOneMinute(DRAFT)
        val newerPublished = createClassifiedProductAfterOneMinute(PUBLISHED)
        val newerDraft = createClassifiedProductAfterOneMinute(DRAFT)

        val firstPage = brandUser.getClassifiedOptions(pageNumber = 1, pageSize = 3)
        val secondPage = brandUser.getClassifiedOptions(pageNumber = 2, pageSize = 3)

        assertThat(firstPage.products.map { it.token })
            .containsExactly(olderDraft.token, newerDraft.token, olderPublished.token)
        assertThat(secondPage.products.map { it.token }).containsExactly(newerPublished.token)
    }

    @Test
    fun `pages products created at the same time by token`() {
        val productTokens = (1..5).map {
            val product = createProduct()
            classify(product, product.redOption)
            product.token
        }

        val pages = (1L..3L).map { pageNumber ->
            brandUser.getClassifiedOptions(pageNumber = pageNumber, pageSize = 2).products.map { it.token }
        }

        assertThat(pages.flatten()).containsExactlyElementsOf(productTokens.sortedBy { it })
    }

    @Test
    fun `rejects a page size above the maximum`() {
        assertThatThrownBy {
            brandUser.getClassifiedOptions(pageSize = 1_001)
        }.isBadRequest("pageSize must be between 1 and 1000")
    }

    private fun createProduct(
        owningBrand: BrandEvent = brand,
        lifecycleState: Product.LifecycleState = PUBLISHED,
    ): Product {
        return productBuilderProvider.get()
            .setName("Imported from Shopify")
            .setLifecycleState(lifecycleState)
            .addProductOptions(
                ProductOption(
                    variations = listOf(ProductVariation("color", "red")),
                    wholesalePriceCents = 10_00L,
                    retailPriceCents = 20_00L,
                ),
                ProductOption(
                    variations = listOf(ProductVariation("color", "blue")),
                    wholesalePriceCents = 10_00L,
                    retailPriceCents = 20_00L,
                ),
            )
            .build(owningBrand)
    }

    private fun createClassifiedProductAfterOneMinute(lifecycleState: Product.LifecycleState): Product {
        clock.advance(1, TimeUnit.MINUTES)
        val product = createProduct(lifecycleState = lifecycleState)
        classify(product, product.redOption)
        return product
    }

    private val Product.redOption: Token<PRODUCT_OPTION>
        get() = optionToken("red")

    private val Product.blueOption: Token<PRODUCT_OPTION>
        get() = optionToken("blue")

    private fun Product.optionToken(color: String): Token<PRODUCT_OPTION> =
        options.single { option -> option.variations.single().value_ == color }.token!!.toToken()

    private fun classify(
        product: Product,
        vararg optionTokens: Token<PRODUCT_OPTION>,
        deleted: Boolean = false,
        status: PreorderClassificationStatus? = null,
    ) {
        for (optionToken in optionTokens) {
            serviceEventFixture.createPreorderSyncClassifiedProductOption(
                productToken = product.token!!.toToken(),
                productOptionToken = optionToken,
                id = Random.nextLong(),
                deleted = deleted,
                status = status,
            )
        }
    }

    private fun makePreorderWithShipDate(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.orderability.orderabilityType = PREORDER
            dbOption.orderability.expectedShipDate = clock.currentDateTime().plusMonths(2)
            session.update(dbOption)
        }
    }

    private fun BrandUserTester.getClassifiedOptions(
        pageNumber: Long? = null,
        pageSize: Long? = null,
        classificationLastUpdatedAt: Long? = null,
    ): GetBrandPreorderSyncClassifiedOptionsResponse {
        return action<GetBrandPreorderSyncClassifiedOptionsAction>().getBrandPreorderSyncClassifiedOptions(
            pageNumberParam = pageNumber,
            pageSizeParam = pageSize,
            classificationLastUpdatedAt = classificationLastUpdatedAt,
        )
    }
}
