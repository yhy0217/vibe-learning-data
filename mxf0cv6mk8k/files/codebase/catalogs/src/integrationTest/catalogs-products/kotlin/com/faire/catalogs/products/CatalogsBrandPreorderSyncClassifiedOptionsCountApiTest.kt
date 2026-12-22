package com.faire.catalogs.products

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.endpoint.GetBrandPreorderSyncClassifiedOptionsCountAction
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
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.Product.LifecycleState.UNPUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductOption.OrderabilityType.PREORDER
import com.faire.proto.data.ProductVariation
import com.faire.proto.product.GetBrandPreorderSyncClassifiedOptionsCountResponse
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.createPreorderSyncClassifiedProductOption
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import kotlin.random.Random

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class CatalogsBrandPreorderSyncClassifiedOptionsCountApiTest {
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
    fun `counts every product with a classified option`() {
        val published = createProduct()
        classify(published, published.redOption)

        val finished = createProduct()
        classify(finished, finished.redOption)
        makePreorderWithShipDate(finished.redOption)

        val draft = createProduct(lifecycleState = DRAFT)
        classify(draft, draft.redOption)

        createProduct()

        val noLongerClassified = createProduct()
        classify(noLongerClassified, noLongerClassified.redOption, deleted = true)

        assertThat(brandUser.getClassifiedOptionsCount().count).isEqualTo(3)
    }

    @Test
    fun `counts classified drafts and published products separately`() {
        val draft = createProduct(lifecycleState = DRAFT)
        classify(draft, draft.redOption, draft.blueOption)
        val published = createProduct()
        classify(published, published.redOption)
        val unpublished = createProduct(lifecycleState = UNPUBLISHED)
        classify(unpublished, unpublished.redOption)
        val unclassifiedDraft = createProduct(lifecycleState = DRAFT)
        classify(unclassifiedDraft, unclassifiedDraft.redOption, deleted = true)

        val response = brandUser.getClassifiedOptionsCount()

        assertThat(response.count).isEqualTo(2)
        assertThat(response.draftCount).isEqualTo(1)
        assertThat(response.publishedCount).isEqualTo(1)
    }

    @Test
    fun `counts draft and published products with a classified option that was never applied`() {
        val appliedToFaireProductAt = clock.currentDateTime()
        val unappliedDraft = createProduct(lifecycleState = DRAFT)
        classify(unappliedDraft, unappliedDraft.redOption)
        val partlyAppliedPublished = createProduct()
        classify(
            partlyAppliedPublished,
            partlyAppliedPublished.redOption,
            appliedToFaireProductAt = appliedToFaireProductAt,
        )
        classify(partlyAppliedPublished, partlyAppliedPublished.blueOption)
        val appliedPublished = createProduct()
        classify(
            appliedPublished,
            appliedPublished.redOption,
            appliedPublished.blueOption,
            appliedToFaireProductAt = appliedToFaireProductAt,
        )
        val unappliedUnpublished = createProduct(lifecycleState = UNPUBLISHED)
        classify(unappliedUnpublished, unappliedUnpublished.redOption)
        val noLongerClassified = createProduct()
        classify(noLongerClassified, noLongerClassified.redOption, deleted = true)

        val response = brandUser.getClassifiedOptionsCount()

        assertThat(response.notAppliedCount).isEqualTo(2)
        assertThat(response.publishedCount).isEqualTo(2)
    }

    @Test
    fun `counts only options detected as preorders and not deleted`() {
        val detected = createProduct()
        classify(detected, detected.redOption, status = PreorderClassificationStatus.DETECTED_PREORDER)
        val notDetected = createProduct()
        classify(notDetected, notDetected.redOption, status = PreorderClassificationStatus.NOT_DETECTED_PREORDER)
        val unmatched = createProduct()
        classify(unmatched, unmatched.redOption, status = PreorderClassificationStatus.PRODUCTS_UNMATCHED)
        val detectedButDeleted = createProduct()
        classify(
            detectedButDeleted,
            detectedButDeleted.redOption,
            deleted = true,
            status = PreorderClassificationStatus.DETECTED_PREORDER,
        )

        val response = brandUser.getClassifiedOptionsCount()

        assertThat(response.publishedCount).isEqualTo(1)
        assertThat(response.notAppliedCount).isEqualTo(1)
    }

    @Test
    fun `counts zero drafts when every classified product is published`() {
        val published = createProduct()
        classify(published, published.redOption)

        val response = brandUser.getClassifiedOptionsCount()

        assertThat(response.draftCount).isEqualTo(0)
        assertThat(response.publishedCount).isEqualTo(1)
    }

    @Test
    fun `counts zero published when every classified product is a draft`() {
        val draft = createProduct(lifecycleState = DRAFT)
        classify(draft, draft.redOption)

        val response = brandUser.getClassifiedOptionsCount()

        assertThat(response.draftCount).isEqualTo(1)
        assertThat(response.publishedCount).isEqualTo(0)
    }

    @Test
    fun `counts a product once when several of its options are classified`() {
        val product = createProduct()
        classify(product, product.redOption, product.blueOption)

        assertThat(brandUser.getClassifiedOptionsCount().count).isEqualTo(1)
    }

    @Test
    fun `does not count another brand's products`() {
        val otherBrandProduct = createProduct(brandBuilderProvider.get().build())
        classify(otherBrandProduct, otherBrandProduct.redOption)

        val response = brandUser.getClassifiedOptionsCount()

        assertThat(response.count).isEqualTo(0L)
    }

    @Test
    fun `only counts options classified in the last 7 days`() {
        val stale = createProduct()
        classify(stale, stale.redOption)

        clock.advance(8, TimeUnit.DAYS)
        val recent = createProduct()
        classify(recent, recent.redOption)
        val recentOnly = brandUser.getClassifiedOptionsCount()

        clock.advance(8, TimeUnit.DAYS)
        val noneRecent = brandUser.getClassifiedOptionsCount()

        assertThat(recentOnly.count).isEqualTo(1)
        assertThat(noneRecent.count).isEqualTo(0)
    }

    @Test
    fun `only counts options classified after classificationLastUpdatedAt`() {
        val dismissed = createProduct()
        classify(dismissed, dismissed.redOption)
        val dismissedAt = clock.currentTimeMillis()

        val countAtDismissal = brandUser.getClassifiedOptionsCount(
            classificationLastUpdatedAt = dismissedAt,
        )
        assertThat(countAtDismissal.count).isEqualTo(0)

        clock.advance(1, TimeUnit.HOURS)
        val newlyClassified = createProduct(lifecycleState = DRAFT)
        classify(newlyClassified, newlyClassified.redOption)

        val response = brandUser.getClassifiedOptionsCount(
            classificationLastUpdatedAt = dismissedAt,
        )

        assertThat(response.count).isEqualTo(1)
        assertThat(response.draftCount).isEqualTo(1)
        assertThat(response.publishedCount).isEqualTo(0)
        assertThat(brandUser.getClassifiedOptionsCount().count).isEqualTo(2)
    }

    @Test
    fun `does not count an option classified at exactly classificationLastUpdatedAt`() {
        val product = createProduct()
        classify(product, product.redOption)

        val response = brandUser.getClassifiedOptionsCount(
            classificationLastUpdatedAt = clock.currentTimeMillis(),
        )

        assertThat(response.count).isEqualTo(0)
    }

    @Test
    fun `classificationLastUpdatedAt does not widen the 7 day window`() {
        val stale = createProduct()
        classify(stale, stale.redOption)
        val longAgo = clock.currentTimeMillis() - TimeUnit.DAYS.toMillis(1)

        clock.advance(8, TimeUnit.DAYS)

        val response = brandUser.getClassifiedOptionsCount(
            classificationLastUpdatedAt = longAgo,
        )

        assertThat(response.count).isEqualTo(0)
    }

    @Test
    fun `rejects a classificationLastUpdatedAt that is not epoch milliseconds`() {
        assertThatThrownBy {
            brandUser.getClassifiedOptionsCount(classificationLastUpdatedAt = -1)
        }.isBadRequest("classificationLastUpdatedAt must be epoch milliseconds")
        assertThatThrownBy {
            brandUser.getClassifiedOptionsCount(classificationLastUpdatedAt = Long.MAX_VALUE)
        }.isBadRequest("classificationLastUpdatedAt must be epoch milliseconds")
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
        appliedToFaireProductAt: DateTime? = null,
    ) {
        for (optionToken in optionTokens) {
            serviceEventFixture.createPreorderSyncClassifiedProductOption(
                productToken = product.token!!.toToken(),
                productOptionToken = optionToken,
                id = Random.nextLong(),
                deleted = deleted,
                status = status,
                appliedToFaireProductAt = appliedToFaireProductAt,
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

    private fun BrandUserTester.getClassifiedOptionsCount(
        classificationLastUpdatedAt: Long? = null,
    ): GetBrandPreorderSyncClassifiedOptionsCountResponse {
        return action<GetBrandPreorderSyncClassifiedOptionsCountAction>()
            .getBrandPreorderSyncClassifiedOptionsCount(classificationLastUpdatedAt)
    }
}
