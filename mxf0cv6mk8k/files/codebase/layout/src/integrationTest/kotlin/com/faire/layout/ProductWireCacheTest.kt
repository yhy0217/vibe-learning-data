package com.faire.layout

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.catalogs.products.ProductOptionEvent
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.WireCache
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.jobqueue.TestJobPublisher
import com.faire.layout.persistence.DbLayoutProductVariationMap
import com.faire.layout.persistence.DbLayoutProductVariationMapTable
import com.faire.layout.persistence.DbProduct
import com.faire.layout.persistence.DbProduct.Companion.getProductsByTokens
import com.faire.layout.persistence.DbProductOption
import com.faire.layout.persistence.DbProductOptionTable
import com.faire.layout.persistence.ProductsQueries
import com.faire.layout.replication.SimpleProductVariationMapEntry
import com.faire.layout.replication.SimpleProductVariationMapEntry.Companion.COLOR_VARIATION_NAME
import com.faire.layout.users.RetailerUserTester
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariationMap
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductWireCacheTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var wireCache: WireCache

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: Clock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: BrandEvent

    private lateinit var product: ProductEvent

    private lateinit var productOption: ProductOptionEvent

    @BeforeEach
    fun beforeEach() {
        brand = testSetupHelper.createBrand(
            name = "Coffee Brand",
            firstOrderMinimumAmountCents = 200_00,
            reorderMinimumAmountCents = 100_00,
            shipsFromCountry = Country.USA,
            forbidsOnlineOnlyRetailers = true,
            initialProductCount = 0,
        )
        product = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Sky Blue Jeans",
            perStyleMinOrderQuantity = 3L,
            unitMultiplier = 1L,
            createProductOption = false,
            score = 1001L,
            makerBestSeller = true,
            madeInCountry = Country.VNM,
            hasActiveCustomizations = true,
            backorderedUntilDate = clock.currentDateTime().plusDays(7),
            expectedShipDate = clock.currentDateTime().plusDays(8),
            images = getImages(),
        )

        productOption = testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            brandToken = brand.token,
            expectedShipDate = product.expectedShipDate,
            expectedShipWindowDays = product.expectedShipWindowDays,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache updated when product and product option get updated`() {
        val retailerUser = retailerUserTesterFactory.create()

        verifyWireCacheProduct(retailerUser)

        product = testSetupHelper.updateProduct(product.token) { event ->
            event.copy(name = "New Sky Blue Jeans", description = "New description")
        }

        verifyWireCacheProduct(retailerUser)

        testSetupHelper.createProductOption(
            productToken = product.token,
            orderabilityType = ProductOption.OrderabilityType.IMMEDIATE,
            brandToken = brand.token,
            expectedShipDate = product.expectedShipDate,
            expectedShipWindowDays = product.expectedShipWindowDays,
        )
        jobPublisher.processJobs()

        verifyWireCacheProduct(retailerUser)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache updated when product and product variation map get updated`() {
        val retailerUser = retailerUserTesterFactory.create()

        verifyWireCacheProduct(retailerUser)

        testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = COLOR_VARIATION_NAME,
                    values = listOf("Red", "Blue", "Green"),
                ),
            ),
        )
        jobPublisher.processJobs()
        verifyWireCacheProduct(retailerUser)

        testSetupHelper.createProductVariationMap(
            productToken = product.token,
            brandToken = brand.token,
            entries = listOf(
                SimpleProductVariationMapEntry(
                    name = COLOR_VARIATION_NAME,
                    values = listOf("Red", "Yellow", "Green"),
                ),
            ),
        )
        jobPublisher.processJobs()
        verifyWireCacheProduct(retailerUser)
    }

    private fun verifyWireCacheProduct(retailerUser: RetailerUserTester) {
        val productToken: Token<PRODUCT> = product.token
        retailerUser.inSession {
            transactor.callPrimaryReadOnly { session ->
                val dbProduct = ProductsQueries.findByToken(session, productToken)
                val wireCacheLayoutProducts = wireCache.getProductsByTokens(listOf(productToken))[productToken]
                assertThat(wireCacheLayoutProducts).isNotNull()
                assertProductEventEqualToProduct(session, dbProduct, wireCacheLayoutProducts!!)
            }
        }
    }

    private fun assertProductEventEqualToProduct(session: ReadSession, dbProduct: DbProduct, product: LayoutProduct) {
        with(product) {
            assertThat(token).isEqualTo(dbProduct.token.id)
            assertThat(brandToken).isEqualTo(dbProduct.brandToken.id)
            assertThat(state).isEqualTo(dbProduct.state)
            assertThat(machineTranslatedEnglishName).isEqualTo(dbProduct.machineTranslatedEnglishName)
            assertThat(makerBestSeller).isEqualTo(dbProduct.makerBestSeller)
            assertThat(machineTranslatedEnglishDescription).isEqualTo(dbProduct.machineTranslatedEnglishDescription)
            assertThat(description).isEqualTo(dbProduct.getEnglishDescription())
            assertThat(images.map { it.token }).containsExactlyInAnyOrderElementsOf(
                dbProduct.images.map { it.token.id },
            )
            assertThat(version).isEqualTo(dbProduct.version)
            assertThat(createdAt).isEqualTo(dbProduct.createdAt.millis)
            assertThat(hasPrePacksAvailable).isFalse()
            assertThat(taxonomyTypeToken).isEqualTo(dbProduct.taxonomyTypeToken?.id)
            if (dbProduct.taxonomyType != null) {
                assertThat(taxonomyType).isNotNull()
                assertThat(taxonomyType?.token).isEqualTo(dbProduct.taxonomyType?.token?.id)
                assertThat(taxonomyType?.name).isEqualTo(dbProduct.taxonomyType?.name)
            } else {
                assertThat(taxonomyType).isNull()
            }
            assertThat(firstPurchasableAt).isEqualTo(dbProduct.firstPurchasableAt?.millis)

            val dbProductOptions = findProductOptionsByProductToken(session, dbProduct.token)
            assertDbProductOptionsEqualToProductOptions(session, dbProductOptions, optionTokens)

            val dbLayoutProductVariationMap = findProductVariationMapByProductToken(session, dbProduct.token)
            assertDbVariationMapEqualToProductVariationMap(session, dbLayoutProductVariationMap, variationMap)
        }
    }

    private fun assertDbProductOptionsEqualToProductOptions(
        session: ReadSession,
        dbProductOptions: List<DbProductOption>,
        productOptionTokens: List<String>,
    ) {
        val dbProductOptionTokens = dbProductOptions.map { it.token.id }
        assertThat(dbProductOptionTokens).containsExactlyInAnyOrderElementsOf(productOptionTokens)
    }

    private fun assertDbVariationMapEqualToProductVariationMap(
        session: ReadSession,
        dbLayoutProductVariationMap: DbLayoutProductVariationMap?,
        variationMap: ProductVariationMap?,
    ) {
        if (dbLayoutProductVariationMap == null) {
            assertThat(variationMap).isNull()
            return
        }

        assertThat(wireAdapter.toWire(dbLayoutProductVariationMap)).isEqualTo(variationMap)
    }

    private fun getImages(): List<Image> {
        val firstImage = Image(
            Token.generate<IMAGE>().id,
            width = 640,
            height = 480,
            tags = listOf("cool", "hip"),
            type = Image.Type.PRODUCT,
            sequence = 0,
            url = "http://pics.com/first.bmp",
        )
        val secondImage = Image(
            Token.generate<IMAGE>().id,
            width = 1024,
            height = 768,
            tags = listOf("big", "warm"),
            type = Image.Type.PRODUCT,
            sequence = 1,
            url = "http://pics.com/second.bmp",
        )
        return listOf(firstImage, secondImage)
    }

    private fun findProductOptionsByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbProductOption> {
        return session.createYawnCriteria(DbProductOptionTable) { productOptions ->
            addEq(productOptions.productToken, productToken)
        }.list()
    }

    private fun findProductVariationMapByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): DbLayoutProductVariationMap? {
        return session.createYawnCriteria(DbLayoutProductVariationMapTable) { variations ->
            addEq(variations.productToken, productToken)
        }.uniqueResult()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache returns product with taxonomyType populated`() {
        val taxonomyType = testSetupHelper.createTaxonomyType(name = "Home & Garden")
        val productWithTaxonomy = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            name = "Garden Towel",
            description = "A beautiful garden towel",
            taxonomyType = "Home & Garden",
            createProductOption = false,
        )

        val retailerUser = retailerUserTesterFactory.create()
        retailerUser.inSession {
            transactor.callPrimaryReadOnly { _ ->
                val wireCacheLayoutProduct = wireCache.getProductsByTokens(listOf(productWithTaxonomy.token))[productWithTaxonomy.token]

                assertThat(wireCacheLayoutProduct).isNotNull()
                assertThat(wireCacheLayoutProduct?.taxonomyType).isNotNull()
                assertThat(wireCacheLayoutProduct?.taxonomyType?.token).isEqualTo(taxonomyType.token.id)
                assertThat(wireCacheLayoutProduct?.taxonomyType?.name).isEqualTo(taxonomyType.name)
                assertThat(wireCacheLayoutProduct?.taxonomyTypeToken).isEqualTo(taxonomyType.token.id)
            }
        }
    }

    @Test
    fun `toWire includes non-purchasable options and keeps purchasable-derived fields`() {
        val shipDate = clock.currentDateTime().plusDays(30)
        val differentShipDate = clock.currentDateTime().plusDays(60)

        val oosProduct = testSetupHelper.createProductForBrand(
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
            allowSalesWhenOutOfStock = false,
            preorderable = true,
            expectedShipDate = shipDate,
            createProductOption = false,
        )
        val firstOption = testSetupHelper.createProductOption(
            productToken = oosProduct.token,
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = shipDate,
            expectedShipWindowDays = 30,
            soldInPrePacks = true,
        )
        val secondOption = testSetupHelper.createProductOption(
            productToken = oosProduct.token,
            brandToken = brand.token,
            state = Product.State.SALES_PAUSED,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            orderabilityType = ProductOption.OrderabilityType.PREORDER,
            expectedShipDate = differentShipDate,
            expectedShipWindowDays = 30,
        )

        with(testSetupHelper.getLayoutProduct(oosProduct)) {
            assertThat(optionTokens).containsExactlyInAnyOrder(firstOption.token.id, secondOption.token.id)
            assertThat(options.map { it.token }).containsExactlyInAnyOrder(firstOption.token.id, secondOption.token.id)
            assertThat(hasPrePacksAvailable).isFalse()
            assertThat(hasMixedShipDates).isFalse()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `WireCache preserves original name and description when machine-translated text is blank`() {
        val retailerUser = retailerUserTesterFactory.create()

        product = testSetupHelper.updateProduct(product.token) { event ->
            event.copy(
                name = "Original Sky Blue Jeans",
                description = "Original jeans description.",
                machineTranslatedEnglishName = "",
                machineTranslatedEnglishDescription = "   ",
            )
        }

        val cachedProduct = retailerUser.inSession {
            wireCache.getProductsByTokens(listOf(product.token)).getValue(product.token)
        }

        with(cachedProduct) {
            assertThat(name).isEqualTo("Original Sky Blue Jeans")
            assertThat(description).isEqualTo("Original jeans description.")
            assertThat(machineTranslatedEnglishName).isEqualTo("")
            assertThat(machineTranslatedEnglishDescription).isEqualTo("   ")
        }
    }
}
