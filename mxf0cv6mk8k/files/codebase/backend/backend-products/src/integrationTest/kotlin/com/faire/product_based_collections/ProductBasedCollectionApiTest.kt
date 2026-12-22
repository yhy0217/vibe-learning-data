package com.faire.product_based_collections

import com.faire.address.Country
import com.faire.address.GeoConstraints
import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.api.isNotFound
import com.faire.app.AppHeaders
import com.faire.app.AppIdentifiers
import com.faire.brand.audiences.UpdateBrandAudienceIsApparelTask
import com.faire.brand.editBrand
import com.faire.brand.getProductBasedCollectionMetadata
import com.faire.brand.mid_price_point_xp.ShowroomTestUtils
import com.faire.brand.promos.BrandPromoCollectionEditTestQueries
import com.faire.brand.promos.createProductBasedCollectionPromoCollection
import com.faire.brand.promos.getBrandPromoCollection
import com.faire.brand.shop_preferences.getShopPreferences
import com.faire.brand.shop_preferences.updateShopPreferences
import com.faire.capabilities.proto.CapabilityEnum
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.updateProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.core.time.TestClock
import com.faire.crm.brand.createBrandPromoCollectionRetailerTarget
import com.faire.events.ImpressionTester
import com.faire.images.uploadImage
import com.faire.orders.advanceToDelivered
import com.faire.orders.submitOrder
import com.faire.persistence.Transactor
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.product.ProductQueries
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124
import com.faire.proto.badges.Badge
import com.faire.proto.currency.CurrencyUnit.EUR
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.CountryGroup.EUROPE
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.LeanProductTile
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionItem
import com.faire.proto.data.ProductBasedCollectionSearchRequest
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.restricted_products.AlcoholSetting
import com.faire.restricted_products.RestrictedProductType
import com.faire.restricted_products.TaxonomyRestrictionFixtures
import com.faire.retailers.admin.confirmRetailerIdentity
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.taxonomy.createTaxonomyType
import com.faire.taxonomy.getTaxonomyTypes
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByFingerprint
import com.faire.test_scenario.ProductBasedCollectionTestScenario
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var showroomTestUtils: ShowroomTestUtils

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var productBasedCollectionTestScenarioFactory: ProductBasedCollectionTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var impressionTester: ImpressionTester

    @Inject
    private lateinit var taxonomyRestrictionFixtures: TaxonomyRestrictionFixtures

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var testProduct1: Product
    private lateinit var testProduct2: Product
    private lateinit var testProduct3: Product
    private lateinit var testProduct4: Product
    private lateinit var preorderProduct: Product
    private lateinit var testBrand1: Brand
    private lateinit var brandUser1: BrandUserTester
    private lateinit var brandUser2: BrandUserTester
    private lateinit var topShopBrandUser: BrandUserTester
    private lateinit var thumbnailImage1: Image
    private lateinit var thumbnailImage2: Image

    private lateinit var adminUser: AdminUserTester

    @Before
    fun setup() {
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_PRODUCT_BASED_COLLECTION_261124, false)
        val scenario = testScenarioRunner.setup(productBasedCollectionTestScenarioFactory)

        // Initialize fields from scenario
        testProduct1 = scenario.testProduct1
        testProduct2 = scenario.testProduct2
        testProduct3 = scenario.testProduct3
        testProduct4 = scenario.testProduct4
        preorderProduct = scenario.preorderProduct
        testBrand1 = scenario.testBrand1
        brandUser1 = scenario.brandUser1
        brandUser2 = scenario.brandUser2
        topShopBrandUser = scenario.topShopBrandUser
        thumbnailImage1 = scenario.thumbnailImage1
        thumbnailImage2 = scenario.thumbnailImage2
        adminUser = scenario.adminUser
    }

    @Test
    @RunJobs
    fun `product-based collection page does not return showroom badges`() {
        val brand = brandBuilderProvider.get().setPrimaryCategory(Brand.PrimaryCategory.WOMENS_APPAREL).build()
        val product = productBuilderProvider.get().setTaxonomyType("Dress - Women's").build(brand)
        clock.advance(45, TimeUnit.DAYS)
        showroomTestUtils.makeShowroomBrands(listOf(brand))

        taskRunner.runTask<UpdateBrandAudienceIsApparelTask>()

        val brandUser = brandUserTesterFactory.signUp(brandToken = brand.token!!)
        val brandImage = brandUser.uploadImage()

        val publishedCollectionToken = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product),
                brandToken = brand.token!!,
                thumbnailImage = brandImage,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val retailerUser = retailerUserTesterFactory.signUp()

        val badgeTypes =
            retailerUser.getRetailerProductBasedCollection(publishedCollectionToken).productTiles.flatMap { tile ->
                tile.badgeList!!.badges.map { badge -> badge.type }
            }

        assertThat(badgeTypes).doesNotContain(Badge.BadgeType.SHOWROOM)
    }

    @Test
    fun `returns minOrderAmount in getRetailerProductBasedCollectionResponse`() {
        val publishedCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val retailerUser = retailerUserTesterFactory.signUp()

        with(retailerUser.getRetailerProductBasedCollection(publishedCollectionToken).productCollection!!) {
            assertThat(brandReviewsSummary).isNull()
            assertThat(minimumOrderAmount).isEqualTo(testBrand1.firstOrderMinimumAmount)
        }

        retailerUser.submitOrder(testProduct1).advanceToDelivered()

        with(retailerUser.getRetailerProductBasedCollection(publishedCollectionToken).productCollection!!) {
            assertThat(brandReviewsSummary).isNull()
            assertThat(minimumOrderAmount).isEqualTo(testBrand1.minimumOrderAmount)
        }
    }

    @Test
    fun `brand creating a published product based collection`() {
        // Collection has one item (product)
        val productBasedCollectionToCreate = productBasedCollectionUtils.createProductBasedCollectionProto(
            products = listOf(testProduct1),
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )
        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate)

        productBasedCollectionUtils.assertProductBasedCollectionResponseIsValid(
            originalToken = null,
            productBasedCollectionResponse = productBasedCollectionResponse,
            productBasedCollectionRequest = productBasedCollectionToCreate,
        )
    }

    @Test
    fun `brand creating a draft product based collection`() {
        // Collection has one item (product)
        val productBasedCollectionToCreate = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, testProduct1),
            state = ProductBasedCollectionState.DRAFT,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )
        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate)

        productBasedCollectionUtils.assertProductBasedCollectionResponseIsValid(
            originalToken = null,
            productBasedCollectionResponse = productBasedCollectionResponse,
            productBasedCollectionRequest = productBasedCollectionToCreate,
        )
    }

    @Test
    fun `brand cannot create a collection on behalf of another brand`() {
        // This Product Based Collection request comes from a different (spoofed) brand -> brandUser2
        val notOwnedProductBasedCollectionToCreate = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser2.brandToken, testProduct2),
            state = ProductBasedCollectionState.DRAFT,
            brandToken = brandUser2.brandToken,
            thumbnailImage = thumbnailImage2,
        )

        assertThatThrownBy {
            brandUser1.createProductBasedCollection(notOwnedProductBasedCollectionToCreate)
        }.isForbidden()
    }

    @Test
    fun `brand cannot add another brand's product when creating a collection`() {
        val request = productBasedCollectionUtils.createProductBasedCollectionProto(
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                testProduct3,
            ),
            state = ProductBasedCollectionState.DRAFT,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        assertThatThrownBy {
            brandUser1.createProductBasedCollection(request)
        }.isBadRequest("Invalid product token ${testProduct3.token}")
    }

    @Test
    fun `create and update pbc should get same response as get pbc`() {
        val createdPbc = brandUser1.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUser1.brandToken,
                    testProduct1,
                ),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )
        val updatedPbc = brandUser1.updateProductBasedCollection(createdPbc)
        val getPbc = brandUser1.getBrandProductBasedCollection(createdPbc.token!!.toToken()).productCollection!!

        assertThat(createdPbc).usingRecursiveComparison().isEqualTo(getPbc.copy(version = 2))
        assertThat(updatedPbc).usingRecursiveComparison().isEqualTo(getPbc)
    }

    @Test
    fun `get response contains the brand promo collection info`() {
        val pbcToken = brandUser1.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUser1.brandToken,
                    testProduct1,
                ),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val promoCollection = brandUser1.createProductBasedCollectionPromoCollection(
            productBasedCollectionToken = pbcToken,
        )
        val getPbcResponse = brandUser1.getBrandProductBasedCollection(pbcToken)

        with(getPbcResponse.collectionPromo!!) {
            assertThat(brandPromoCollectionToken).isEqualTo(promoCollection.token)
            assertThat(discountBps).isEqualTo(5_00L)
            assertThat(startedAt).isEqualTo(clock.currentTimeMillis())
            assertThat(expiredAt).isNull()
            assertThat(code).isEqualTo("CollectionPromo20")
        }
    }

    @Test
    fun `brand fetching their product based collection and not fetching another brands collection`() {
        val brand2Product = productBuilderProvider.get().build(brandUser2.brandToken.toToken())
        // Collection has one item (product)
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, testProduct1),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )
        val productBasedCollectionToCreate2 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser2.brandToken, brand2Product),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser2.brandToken,
            thumbnailImage = thumbnailImage2,
        )
        // Create two collections
        val productBasedCollectionResponse1 = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)
        val productBasedCollectionResponse2 = brandUser2.createProductBasedCollection(productBasedCollectionToCreate2)

        // Fetch their product based collection
        val brandProductBasedCollection = brandUser1.getBrandProductBasedCollection(
            productBasedCollectionResponse1.token!!.toToken(),
        )
        productBasedCollectionUtils.assertProductBasedCollectionResponseIsValid(
            originalToken = productBasedCollectionResponse1.token,
            productBasedCollectionResponse = brandProductBasedCollection.productCollection!!,
            productBasedCollectionRequest = productBasedCollectionToCreate1,
        )

        // Fetch a product based collection that belongs to a different brand
        assertThatThrownBy {
            brandUser1.getBrandProductBasedCollection(productBasedCollectionResponse2.token!!.toToken())
        }.isForbidden()
    }

    @Test
    fun `brand fetching their product based collection sees enriched product fields`() {
        // Collection has two items (product) - first is case pack and second is open-sizing
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct4,
                preorderProduct,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        // Create two collections
        val productBasedCollectionResponse1 = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)

        // Fetch their product based collection
        val brandProductBasedCollection = brandUser1.getBrandProductBasedCollection(
            productBasedCollectionResponse1.token!!.toToken(),
        )
        productBasedCollectionUtils.assertProductBasedCollectionResponseIsValid(
            originalToken = productBasedCollectionResponse1.token,
            productBasedCollectionResponse = brandProductBasedCollection.productCollection!!,
            productBasedCollectionRequest = productBasedCollectionToCreate1,
        )

        val productBasedCollectionProduct1 = brandProductBasedCollection.productCollection!!.items.first().product!!
        val productBasedCollectionProduct2 = brandProductBasedCollection.productCollection!!.items.last().product!!

        productBasedCollectionUtils.assertProductBasedCollectionProductFields(
            productBasedCollectionProduct = productBasedCollectionProduct1,
            expectedSellingMethods = "Case pack",
            minOptionWholesalePrice = FaireMoney(1000, currency = "USD"),
            maxOptionWholesalePrice = FaireMoney(2000, currency = "USD"),
            minOptionRetailPrice = FaireMoney(2000, currency = "USD"),
            maxOptionRetailPrice = FaireMoney(4000, currency = "USD"),
            brandCode = "Multiple", // product_based_collections.edit.product_multiple_sku.value
        )

        productBasedCollectionUtils.assertProductBasedCollectionProductFields(
            productBasedCollectionProduct = productBasedCollectionProduct2,
            expectedSellingMethods = "Open sizing",
            minOptionWholesalePrice = FaireMoney(4000, currency = "USD"),
            maxOptionWholesalePrice = FaireMoney(4000, currency = "USD"),
            minOptionRetailPrice = FaireMoney(8000, currency = "USD"),
            maxOptionRetailPrice = FaireMoney(8000, currency = "USD"),
            brandCode = "Multiple", // product_based_collections.edit.product_multiple_sku.value
            expectedNonNullShipDate = true,
        )
    }

    @Test
    fun `brand should not be able to fetch nonexistent product based collection`() {
        // Collection has one item (product)
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, testProduct1),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        // Create collection
        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)

        // delete one collection
        brandUser1.deleteProductBasedCollection(productBasedCollectionResponse.token!!.toToken())

        assertThatThrownBy {
            brandUser1.getBrandProductBasedCollection(productBasedCollectionResponse.token!!.toToken())
        }.isNotFound()
    }

    @Test
    fun `brand updating a published product based collection`() {
        val updatedName = "Updated Product Based Collection"
        val updatedDescription = "Updated Product Based Collection Description"
        // Collection has one item (product)
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                testProduct2,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        // Create collection
        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)

        val updatedCollection = productBasedCollectionResponse.copy(
            image = thumbnailImage1,
            name = updatedName,
            description = updatedDescription,
        )

        val updatedProductBasedCollection = brandUser1.updateProductBasedCollection(updatedCollection)

        assertThat(updatedProductBasedCollection.image).isEqualTo(thumbnailImage1)
        assertThat(updatedProductBasedCollection.name).isEqualTo(updatedName)
        assertThat(updatedProductBasedCollection.description).isEqualTo(updatedDescription)
    }

    @Test
    fun `brand attempting an invalid update request with a different token returns notFound`() {
        // Collection has one item (product)
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                testProduct2,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)

        // change the token of the collection. This is not valid.
        val updatedCollection = productBasedCollectionResponse.copy(
            token = Token.generate<PRODUCT_BASED_COLLECTION>().toString(),
        )
        assertThatThrownBy {
            brandUser1.updateProductBasedCollection(updatedCollection)
        }.isNotFound()

        // The DELETED-state branch is covered by ProductBasedCollectionValidatorTest.
    }

    @Test
    fun `updating a collection that contains an item that is already in collection but is unpublished`() {
        val updatedName = "Updated Product Based Collection"
        val updatedDescription = "Updated Product Based Collection Description"

        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUser1.brandToken,
                    testProduct1,
                    testProduct2,
                ),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        // unpublish a product while the user is in the editor
        serviceEventFixture.updateProduct(testProduct2.token!!.toToken()) {
            it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }

        val updatedCollection = productBasedCollectionResponse.copy(
            image = thumbnailImage1,
            name = updatedName,
            description = updatedDescription,
        )

        val updatedProductBasedCollection = brandUser1.updateProductBasedCollection(updatedCollection)

        assertThat(updatedProductBasedCollection.image).isEqualTo(thumbnailImage1)
        assertThat(updatedProductBasedCollection.name).isEqualTo(updatedName)
        assertThat(updatedProductBasedCollection.description).isEqualTo(updatedDescription)
    }

    @Test
    fun `brand deleting a product based collection`() {
        // Collection has one item (product)
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                testProduct2,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        // Create collection
        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)

        assertThatCode {
            brandUser1.deleteProductBasedCollection(productBasedCollectionResponse.token!!.toToken())
        }.doesNotThrowAnyException()

        assertThatThrownBy {
            brandUser1.getBrandProductBasedCollection(productBasedCollectionResponse.token!!.toToken())
        }.isNotFound()
    }

    @Test
    fun `updating non-state fields for based collection will not cancel active promo collection`() {
        val pbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        )
        val promo = brandUser1.createProductBasedCollectionPromoCollection(
            endAt = null,
            productBasedCollectionToken = pbc.token!!.toToken(),
            discountBps = 10_00L,
            geoConstraintsAvailableIn = listOf(),
        )
        brandUser1.updateProductBasedCollection(pbc.copy(name = "another name"))
        with(brandUser1.getBrandPromoCollection(promo.token!!).promoCollection!!) {
            assertThat(state).isEqualTo(BrandPromoCollection.State.ACTIVE)
        }
    }

    @Test
    fun `updating product based collection to archived state will cancel active promo collection`() {
        val toBeArchivedPbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection archived",
            ),
        )
        val toBeArchivedPromo = brandUser1.createProductBasedCollectionPromoCollection(
            endAt = null,
            productBasedCollectionToken = toBeArchivedPbc.token!!.toToken(),
            discountBps = 10_00L,
            geoConstraintsAvailableIn = listOf(),
        )

        clock.advance(1, TimeUnit.DAYS)
        val expectedEndAt = clock.currentTimeMillis()
        brandUser1.updateProductBasedCollection(toBeArchivedPbc.copy(state = ProductBasedCollectionState.ARCHIVED))

        clock.advance(1, TimeUnit.DAYS)

        with(brandUser1.getBrandPromoCollection(toBeArchivedPromo.token!!).promoCollection!!) {
            assertThat(state).isEqualTo(BrandPromoCollection.State.CANCELED)
            assertThat(endAt).isEqualTo(expectedEndAt)
        }
        assertCancellationRecorded(toBeArchivedPromo.token!!.toToken(), expectedEndAt)
    }

    @Test
    fun `updating product based collection item ordering with an active promo, works`() {
        val pbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        )
        brandUser1.createProductBasedCollectionPromoCollection(
            endAt = null,
            productBasedCollectionToken = pbc.token!!.toToken(),
            discountBps = 10_00L,
            geoConstraintsAvailableIn = listOf(),
        )

        val pbcWithOrderingItems = pbc.copy(
            items = listOf(testProduct2, testProduct1).map { product ->
                ProductBasedCollectionItem(
                    product = productBasedCollectionUtils.toProductBasedCollectionProduct(product),
                    brandToken = brandUser1.brandToken,
                )
            },
        )
        brandUser1.updateProductBasedCollection(pbcWithOrderingItems)
    }

    @Test
    fun `deleting product based collection will cancel active promo collection`() {
        val toBeDeletedPbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection deleted",
            ),
        )
        val toBeDeletedPromo = brandUser1.createProductBasedCollectionPromoCollection(
            endAt = null,
            productBasedCollectionToken = toBeDeletedPbc.token!!.toToken(),
            discountBps = 10_00L,
            geoConstraintsAvailableIn = listOf(),
        )

        clock.advance(1, TimeUnit.DAYS)
        val expectedEndAt = clock.currentTimeMillis()
        brandUser1.deleteProductBasedCollection(toBeDeletedPbc.token!!.toToken())

        clock.advance(1, TimeUnit.DAYS)

        with(brandUser1.getBrandPromoCollection(toBeDeletedPromo.token!!).promoCollection!!) {
            assertThat(state).isEqualTo(BrandPromoCollection.State.CANCELED)
            assertThat(endAt).isEqualTo(expectedEndAt)
        }
        assertCancellationRecorded(toBeDeletedPromo.token!!.toToken(), expectedEndAt)
    }

    @Test
    fun `updated product based collection reorders only if state change`() {
        // Collection has one item (product)
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                testProduct2,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        val productBasedCollectionToCreate2 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, testProduct1),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        // Create collections - default ordering is by most recently updated (created date in this case)
        val productBasedCollectionResponse1 = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)
        val productBasedCollectionResponse2 = brandUser1.createProductBasedCollection(productBasedCollectionToCreate2)

        var collectionMetadata = brandUser1.getProductBasedCollectionMetadata(brandUser1.brandToken.toToken())

        assertThat(collectionMetadata.map { it.productBasedCollectionToken })
            .containsExactly(productBasedCollectionResponse2.token, productBasedCollectionResponse1.token)

        val updatedCollection = productBasedCollectionResponse1.copy(image = thumbnailImage1)
        brandUser1.updateProductBasedCollection(updatedCollection)

        collectionMetadata = brandUser1.getProductBasedCollectionMetadata(brandUser1.brandToken.toToken())

        // Order is unchanged as the update is not of the state
        assertThat(collectionMetadata.map { it.productBasedCollectionToken })
            .containsExactly(productBasedCollectionResponse2.token, productBasedCollectionResponse1.token)

        val updatedCollectionWithStateChange =
            productBasedCollectionResponse1.copy(state = ProductBasedCollectionState.ARCHIVED)
        brandUser1.updateProductBasedCollection(updatedCollectionWithStateChange)

        val reorderedCollectionMetadata = brandUser1.getProductBasedCollectionMetadata(brandUser1.brandToken.toToken())
        // Order is changed first PBC is now the first
        assertThat(reorderedCollectionMetadata.map { it.productBasedCollectionToken })
            .containsExactly(productBasedCollectionResponse1.token, productBasedCollectionResponse2.token)
    }

    @Test
    fun `product based collection metadata includes description`() {
        val collectionDescription = "Test Collection Description"
        val productBasedCollectionToCreate = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                testProduct2,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
            description = collectionDescription,
        )

        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate)
        val collectionMetadata = brandUser1.getProductBasedCollectionMetadata(brandUser1.brandToken.toToken())

        assertThat(collectionMetadata).hasSize(1)
        val metadata = collectionMetadata.first()
        assertThat(metadata.productBasedCollectionToken).isEqualTo(productBasedCollectionResponse.token)
        assertThat(metadata.description).isEqualTo(collectionDescription)
    }

    @Test
    fun `unconfirmed retailer does not get product collection if it only has preorders`() {
        val unconfirmedRetailerUser = retailerUserTesterFactory.signUp()
        val confirmedRetailerUser = retailerUserTesterFactory.signUp()

        adminUser.confirmRetailerIdentity(confirmedRetailerUser.retailerToken)

        val preorderProductBasedCollectionProto = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, preorderProduct),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        val preorderCollection = brandUser1.createProductBasedCollection(preorderProductBasedCollectionProto)

        assertThat(
            confirmedRetailerUser.getRetailerProductBasedCollection(preorderCollection.token!!.toToken()).productTiles,
        ).hasSize(1)

        // Unconfirmed retailers should see an empty collection (no products) instead of an error
        assertThat(
            unconfirmedRetailerUser.getRetailerProductBasedCollection(preorderCollection.token!!.toToken()).productTiles,
        ).isEmpty()

        val mixedProductBasedCollectionProto = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                preorderProduct,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        val mixedCollection = brandUser1.createProductBasedCollection(mixedProductBasedCollectionProto)

        assertThat(
            confirmedRetailerUser.getRetailerProductBasedCollection(mixedCollection.token!!.toToken()).productTiles,
        ).hasSize(2)

        assertThat(
            unconfirmedRetailerUser.getRetailerProductBasedCollection(mixedCollection.token!!.toToken()).productTiles,
        ).hasSize(1)
    }

    @Test
    fun `collections fetch the correct ordering of collection items`() {
        // testProduct1 comes before testProduct2
        val productBasedCollectionToCreate1 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct1,
                testProduct2,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        // testProduct2 comes before testProduct1
        val productBasedCollectionToCreate2 = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = productBasedCollectionUtils.createProductBasedCollectionItems(
                brandUser1.brandToken,
                testProduct2,
                testProduct1,
            ),
            state = ProductBasedCollectionState.PUBLISHED,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )

        // Create collections - default ordering is by most recently updated (created date in this case)
        val productBasedCollectionResponse1 = brandUser1.createProductBasedCollection(productBasedCollectionToCreate1)
        val productBasedCollectionResponse2 = brandUser1.createProductBasedCollection(productBasedCollectionToCreate2)

        val collectionMetadata1 =
            brandUser1.getBrandProductBasedCollection(productBasedCollectionResponse1.token!!.toToken())
        val collectionMetadata2 =
            brandUser1.getBrandProductBasedCollection(productBasedCollectionResponse2.token!!.toToken())

        assertThat(collectionMetadata1.productCollection?.items?.map { it.product?.productToken })
            .containsExactly(testProduct1.token, testProduct2.token)
        assertThat(collectionMetadata2.productCollection?.items?.map { it.product?.productToken })
            .containsExactly(testProduct2.token, testProduct1.token)

        val retailer = retailerUserTesterFactory.signUp()
        assertThat(
            retailer.getRetailerProductBasedCollection(productBasedCollectionResponse1.token!!.toToken()).productTiles
                .map { it.product?.token },
        ).containsExactly(testProduct1.token, testProduct2.token)
        assertThat(
            retailer.getRetailerProductBasedCollection(productBasedCollectionResponse2.token!!.toToken()).productTiles
                .map { it.product?.token },
        ).containsExactly(testProduct2.token, testProduct1.token)
    }

    @Test
    fun `brand can view all collections like a retailer`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )
        val draftCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                state = ProductBasedCollectionState.DRAFT,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )
        val retailerUser = retailerUserTesterFactory.signUp()

        assertThat(
            brandUser1.getRetailerProductBasedCollection(publishedCollection.token!!.toToken()).renderableProductTiles
                .map { it.metadata!!.productToken },
        ).containsExactly(testProduct1.token, testProduct2.token)
        assertThat(
            retailerUser.getRetailerProductBasedCollection(publishedCollection.token!!.toToken()).productTiles
                .map { it.product!!.token },
        ).containsExactly(testProduct1.token, testProduct2.token)

        assertThat(
            brandUser1.getRetailerProductBasedCollection(draftCollection.token!!.toToken()).renderableProductTiles
                .map { it.metadata!!.productToken },
        ).containsExactly(testProduct1.token)
        assertThatThrownBy {
            retailerUser.getRetailerProductBasedCollection(draftCollection.token!!.toToken())
        }.isNotFound()
    }

    @Test
    fun `brand is represented to the retailer as a top shop`() {
        val topShopImage = topShopBrandUser.uploadImage()
        val topShopPublishedCollection = topShopBrandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct3),
                brandToken = topShopBrandUser.brandToken,
                thumbnailImage = topShopImage,
            ),
        )

        val retailer = retailerUserTesterFactory.signUp()
        val retailerProductBasedCollectionResponse =
            retailer.getRetailerProductBasedCollection(topShopPublishedCollection.token!!.toToken())
        assertThat(
            retailerProductBasedCollectionResponse.productCollection?.brandIsTopShop,
        ).isTrue()
    }

    @Test
    fun `retailer collection should record product impressions`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val retailer = retailerUserTesterFactory.signUp()
        val retailerProductBasedCollectionResponse =
            retailer.getRetailerProductBasedCollection(publishedCollection.token!!.toToken())

        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isNotEmpty()

        val requestId = productImpressions.first().requestId
        assertThat(requestId).isEqualTo(retailerProductBasedCollectionResponse.productCollection?.requestId)
        assertThat(productImpressions.first().productToken).isEqualTo(testProduct1.token)
    }

    @Test
    fun `retailer collection should generate and record product impression ids`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        // All product tiles in the response have a non-empty impression id
        val retailer = retailerUserTesterFactory.signUp()
        val response = retailer.getRetailerProductBasedCollection(publishedCollection.token!!.toToken())
        assertThat(response.productTiles).isNotEmpty()
        assertThat(response.productTiles).allMatch { it.product!!.impressionId != null }

        // Recorded impressions match the impression id of the tiles in the response
        val productImpressions = impressionTester.getProductImpressions()
        assertThat(productImpressions).isNotEmpty()
        assertThat(productImpressions).allMatch { impressionRecord ->
            impressionRecord.impressionId == response.productTiles.firstOrNull { productTile ->
                impressionRecord.productToken == productTile.product!!.token.toString()
            }!!.product!!.impressionId
        }
    }

    @Test
    fun `preorder products are filtered out from collection for unverified retailers`() {
        val mixedProductCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2, preorderProduct),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val unverifiedRetailer = retailerUserTesterFactory.signUp()
        val verifiedRetailer = retailerUserTesterFactory.signUp()
        adminUser.confirmRetailerIdentity(verifiedRetailer.retailerToken)

        with(unverifiedRetailer.getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken()).productTiles) {
            assertThat(map { it.product?.token }).containsExactlyInAnyOrder(
                testProduct1.token,
                testProduct2.token,
            )
        }

        with(verifiedRetailer.getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken()).productTiles) {
            assertThat(map { it.product?.token }).containsExactlyInAnyOrder(
                testProduct1.token,
                testProduct2.token,
                preorderProduct.token,
            )
        }

        actionScopedRequestInformationProvider.asMobileClient(
            appOs = AppHeaders.APP_OS_ANDROID,
            appId = AppIdentifiers.RETAILER_APP_IDENTIFIER,
            appVersion = "25.0.0",
        ) {
            assertThat(
                unverifiedRetailer.getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken()).productTiles
                    .map { it.product?.token },
            ).containsExactlyInAnyOrder(testProduct1.token, testProduct2.token)

            assertThat(
                verifiedRetailer.getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken()).productTiles
                    .map { it.product?.token },
            ).containsExactlyInAnyOrder(testProduct1.token, testProduct2.token, preorderProduct.token)
        }
    }

    @Test
    fun `alcohol products are filtered out from collection for ineligible retailers`() {
        val unrestrictedTaxonomyType = adminUser.createTaxonomyType("Coffee").type!!
        val restrictedTaxonomyType = adminUser.createTaxonomyType("Beer").type!!
        val brand = brandBuilderProvider.get()
            .setFirstOrderCommissionBps(16_00L)
            .setProfileImage(Image(url = "https://cdn.faire.com/clogs.jpg"))
            .setBasedInCity("Seisbierrum")
            .setBasedIn(Country.CAN)
            .build()
        val brandUser = brandUserTesterFactory.signUp(brand.token!!)
        val brandImage = brandUser.uploadImage()
        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_TAXONOMY_TYPE_TOKENS,
            value = setOf(restrictedTaxonomyType.token!!.toToken()),
        )

        settingsMutator.writeSingleValue(
            setting = AlcoholSetting.ALCOHOL_ENABLED_COUNTRIES,
            value = setOf(Country.CAN),
        )

        val alcoholRestrictedRetailerUser = retailerUserTesterFactory.signUp(country = Country.USA.iso3166alpha3.name)
        val alcoholEnabledRetailerUser = retailerUserTesterFactory.signUp(country = Country.CAN.iso3166alpha3.name)

        val alcoholProduct = productBuilderProvider.get()
            .setName("Beer")
            .setTaxonomyType(restrictedTaxonomyType.name!!)
            .setImages(listOf(Image(url = "https://cdn.faire.com/beer.jpg", type = Image.Type.HERO)))
            .build(brand)

        val nonAlcoholProduct = productBuilderProvider.get()
            .setName("Coffee")
            .setTaxonomyType(unrestrictedTaxonomyType.name!!)
            .setImages(listOf(Image(url = "https://cdn.faire.com/coffee.jpg", type = Image.Type.HERO)))
            .build(brand)

        val mixedProductCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(nonAlcoholProduct, alcoholProduct),
                brandToken = brandUser.brandToken,
                thumbnailImage = brandImage,
            ),
        )

        assertThat(
            alcoholRestrictedRetailerUser
                .getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken())
                .productTiles
                .map { it.product?.token },
        ).containsExactlyInAnyOrder(nonAlcoholProduct.token)

        assertThat(
            alcoholEnabledRetailerUser
                .getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken())
                .productTiles
                .map { it.product?.token },
        ).containsExactlyInAnyOrder(nonAlcoholProduct.token, alcoholProduct.token)

        actionScopedRequestInformationProvider.asMobileClient(
            appOs = AppHeaders.APP_OS_ANDROID,
            appId = AppIdentifiers.RETAILER_APP_IDENTIFIER,
            appVersion = "25.0.0",
        ) {
            assertThat(
                alcoholRestrictedRetailerUser.getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken()).productTiles
                    .map { it.product?.token },
            ).containsExactlyInAnyOrder(nonAlcoholProduct.token)

            assertThat(
                alcoholEnabledRetailerUser.getRetailerProductBasedCollection(mixedProductCollection.token!!.toToken()).productTiles
                    .map { it.product?.token },
            ).containsExactlyInAnyOrder(alcoholProduct.token, nonAlcoholProduct.token)
        }
    }

    @Test
    fun `RetailerProductBasedCollectionResponse responds with valid created_at and updated_at`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val retailerUser = retailerUserTesterFactory.signUp()
        val expectedTime = clock.currentTimeMillis()

        with(retailerUser.getRetailerProductBasedCollection(publishedCollection.token!!.toToken()).productCollection!!) {
            assertThat(updatedAt).isEqualTo(expectedTime)
            assertThat(createdAt).isEqualTo(expectedTime)
        }
    }

    @Test
    fun `RetailerProductBasedCollectionResponse responds with valid collection promo`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val promo = brandUser1.createProductBasedCollectionPromoCollection(
            code = "PbcPromo",
            endAt = null,
            discountBps = 5_00L,
            productBasedCollectionToken = publishedCollection.token!!.toToken(),
            geoConstraintsAvailableIn = listOf(GeoConstraints.USA_GEOCONSTRAINT),
        )
        assertThat(promo.state).isEqualTo(BrandPromoCollection.State.ACTIVE)

        val retailerUser = retailerUserTesterFactory.signUp()

        val response = retailerUser.getRetailerProductBasedCollection(publishedCollection.token!!.toToken())

        with(response.collectionPromo!!) {
            assertThat(code).isEqualTo(promo.code)
            assertThat(brandPromoCollectionToken).isEqualTo(promo.token)
            assertThat(discountBps).isEqualTo(5_00L)
        }
    }

    @Test
    fun `RetailerProductBasedCollectionResponse omits collection promo when retailer is not in targeted audience`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val eligibleRetailer = retailerUserTesterFactory.signUp()
        val ineligibleRetailer = retailerUserTesterFactory.signUp()

        val promo = brandUser1.createProductBasedCollectionPromoCollection(
            code = "PbcSpecificRetailers",
            productBasedCollectionToken = publishedCollection.token!!.toToken(),
            geoConstraintsAvailableIn = listOf(GeoConstraints.USA_GEOCONSTRAINT),
            retailerAudience = BrandPromoCollection.RetailerAudience.SPECIFIC_RETAILERS,
            targetRetailerTokens = listOf(eligibleRetailer.retailerToken),
        )
        serviceEventFixture.createBrandPromoCollectionRetailerTarget(
            brandPromoCollectionToken = promo.token!!.toToken<BRAND_PROMO_COLLECTION>(),
            retailerToken = eligibleRetailer.getRetailerToken(),
        )

        val collectionToken = publishedCollection.token!!.toToken<PRODUCT_BASED_COLLECTION>()
        with(eligibleRetailer.getRetailerProductBasedCollection(collectionToken).collectionPromo!!) {
            assertThat(code).isEqualTo(promo.code)
            assertThat(brandPromoCollectionToken).isEqualTo(promo.token)
        }
        assertThat(ineligibleRetailer.getRetailerProductBasedCollection(collectionToken).collectionPromo).isNull()
    }

    @Test
    fun `RetailerProductBasedCollectionResponse omits collection promo for first-time retailer when audience is existing retailers`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollectionPromoCollection(
            code = "PbcExistingRetailers",
            productBasedCollectionToken = publishedCollection.token!!.toToken(),
            geoConstraintsAvailableIn = listOf(GeoConstraints.USA_GEOCONSTRAINT),
            retailerAudience = BrandPromoCollection.RetailerAudience.EXISTING_RETAILERS,
        )

        val retailerUser = retailerUserTesterFactory.signUp()

        assertThat(
            retailerUser.getRetailerProductBasedCollection(publishedCollection.token!!.toToken()).collectionPromo,
        ).isNull()
    }

    @Test
    fun `RetailerProductBasedCollectionResponse should not include PENDING collection promo`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val promo = brandUser1.createProductBasedCollectionPromoCollection(
            code = "PbcPromo",
            startAt = clock.currentDateTime().plusDays(1),
            endAt = null,
            discountBps = 5_00L,
            productBasedCollectionToken = publishedCollection.token!!.toToken(),
            geoConstraintsAvailableIn = listOf(GeoConstraints.USA_GEOCONSTRAINT),
        )
        assertThat(promo.state).isEqualTo(BrandPromoCollection.State.PENDING)

        val retailerUser = retailerUserTesterFactory.signUp()

        val response = retailerUser.getRetailerProductBasedCollection(publishedCollection.token!!.toToken())

        assertThat(response.collectionPromo).isNull()
    }

    @Test
    fun `vertical imagery is used for collections if the brand's shop preferences are set to show vertical imagery`() {
        val products = List(2) { productBuilderProvider.get().build(testBrand1) }

        val collectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = products,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val retailer = retailerUserTesterFactory.create()

        assertThat(retailer.getRetailerProductBasedCollection(collectionToken).showVerticalImagery).isFalse()

        brandUser1.updateShopPreferences(brandUser1.getShopPreferences().copy(shouldShowVerticalImage = true))

        assertThat(retailer.getRetailerProductBasedCollection(collectionToken).showVerticalImagery).isTrue()
    }

    @Test
    fun `brand can get draft product based collection with 0 item`() {
        val productBasedCollectionToCreate = productBasedCollectionUtils.createProductBasedCollectionProto(
            token = null,
            items = listOf(),
            state = ProductBasedCollectionState.DRAFT,
            brandToken = brandUser1.brandToken,
            thumbnailImage = thumbnailImage1,
        )
        val productBasedCollectionResponse = brandUser1.createProductBasedCollection(productBasedCollectionToCreate)

        productBasedCollectionUtils.assertProductBasedCollectionResponseIsValid(
            originalToken = null,
            productBasedCollectionResponse = productBasedCollectionResponse,
            productBasedCollectionRequest = productBasedCollectionToCreate,
        )

        val collections = brandUser1.getProductBasedCollectionMetadata(brandUser1.brandToken.toToken())
        assertThat(collections).hasSize(1)
    }

    @Test
    @RunJobs
    fun `product based collection items are deleted if the corresponding product becomes unpublished`() {
        val productToUnpublish = productBuilderProvider.get().build(testBrand1)
        val productToDraft = productBuilderProvider.get().build(testBrand1)
        val productToDelete = productBuilderProvider.get().build(testBrand1)
        val productToKeepPublished = productBuilderProvider.get().build(testBrand1)

        val publishedCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(productToUnpublish, productToKeepPublished, productToDraft, productToDelete),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val draftCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                state = ProductBasedCollectionState.DRAFT,
                products = listOf(productToUnpublish, productToDraft, productToDelete),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        serviceEventFixture.updateProduct(productToUnpublish.token!!.toToken()) {
            it.copy(lifecycleState = Product.LifecycleState.UNPUBLISHED)
        }
        assertThat(brandUser1.getBrandProductBasedCollection(publishedCollectionToken).productCollection!!.items).hasSize(3)
        // collection is not published so we can unpublish the last product
        assertThat(brandUser1.getBrandProductBasedCollection(draftCollectionToken).productCollection!!.items).hasSize(2)

        serviceEventFixture.updateProduct(productToDraft.token!!.toToken()) {
            it.copy(lifecycleState = Product.LifecycleState.DRAFT)
        }
        assertThat(brandUser1.getBrandProductBasedCollection(publishedCollectionToken).productCollection!!.items).hasSize(2)
        assertThat(brandUser1.getBrandProductBasedCollection(draftCollectionToken).productCollection!!.items).hasSize(1)

        serviceEventFixture.deleteProduct(
            brandToken = brandUser1.brandToken.toToken(),
            productToken = productToDelete.token!!.toToken<PRODUCT>(),
        )
        assertThat(brandUser1.getBrandProductBasedCollection(publishedCollectionToken).productCollection!!.items).hasSize(1)
        assertThat(brandUser1.getBrandProductBasedCollection(draftCollectionToken).productCollection!!.items).isEmpty()

        transactor.callReplicaReadOnly { session ->
            val dbPublishedProductBasedCollection = ProductBasedCollectionQueries.findByToken(
                session,
                publishedCollectionToken,
            )
            assertThat(dbPublishedProductBasedCollection.items.single().product.token.id)
                .isEqualTo(productToKeepPublished.token)

            val dbDraftProductBasedCollection = ProductBasedCollectionQueries.findByToken(session, draftCollectionToken)
            assertThat(dbDraftProductBasedCollection.items).isEmpty()

            val productTokensRemovedFromCollection = listOf(
                productToUnpublish.token!!,
                productToDraft.token!!,
                productToDelete.token!!,
            ).map { it.toToken<PRODUCT>() }
            assertThat(ProductQueries.findByTokens(session, productTokensRemovedFromCollection)).hasSize(3)
        }
    }

    @Test
    fun `search returns bad request for null query`() {
        assertThatThrownBy {
            brandUser1.api<ProductBasedCollectionApi>().search(
                ProductBasedCollectionSearchRequest(maxResults = null, query = null),
            )
        }.isBadRequest("query is required")
    }

    @Test
    fun `search returns results for existing product based collections`() {
        val publishedCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val invalidQueryResults = brandUser1.searchProductBasedCollections("abc")
        assertThat(invalidQueryResults).isEmpty()

        val validQueryResults = brandUser1.searchProductBasedCollections("brand1")
        assertThat(validQueryResults).hasSize(1)
        with(validQueryResults.single()) {
            assertThat(productBasedCollectionToken).isEqualTo(publishedCollectionToken.id)
            assertThat(state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
            assertThat(name).isEqualTo("brand1 collection")
            assertThat(total_items).isEqualTo(2)
            assertThat(createdAt).isEqualTo(clock.currentTimeMillis())
            assertThat(updatedAt).isEqualTo(clock.currentTimeMillis())
            assertThat(image?.url).isEqualTo(thumbnailImage1.url)
            assertThat(collectionPromoToken).isEqualTo(null)
        }

        val unauthorisedQueryResults = brandUser2.searchProductBasedCollections("brand1")
        assertThat(unauthorisedQueryResults).isEmpty()
    }

    @Test
    fun `search pbc results returns collection promo info`() {
        val publishedCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val promoCollection = brandUser1.createProductBasedCollectionPromoCollection(
            code = "PbcPromo",
            endAt = null,
            discountBps = 5_00L,
            productBasedCollectionToken = publishedCollectionToken,
            geoConstraintsAvailableIn = listOf(GeoConstraints.USA_GEOCONSTRAINT),
        )

        val validQueryResults = brandUser1.searchProductBasedCollections("brand1")
        assertThat(validQueryResults).hasSize(1)
        with(validQueryResults.single()) {
            assertThat(productBasedCollectionToken).isEqualTo(publishedCollectionToken.id)
            assertThat(collectionPromoToken).isEqualTo(promoCollection.token)
        }
    }

    @Test
    fun `searching pbc with display promo returns display image in results`() {
        val displayImage = brandUser1.uploadImage()
        val featuredImage = brandUser1.uploadImage()
        val displayPromo = productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(displayImage)
        val pbc = brandUser1.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(
                    brandUser1.brandToken,
                    testProduct1,
                ),
                brandToken = brandUser1.brandToken,
                thumbnailImage = featuredImage,
                productBasedCollectionPromos = listOf(displayPromo),
            ),
        )

        val validQueryResults = brandUser1.searchProductBasedCollections("Collection")
        assertThat(validQueryResults).hasSize(1)
        with(validQueryResults.single()) {
            assertThat(productBasedCollectionToken).isEqualTo(pbc.token)
            assertThat(image?.url).isNotEqualTo(featuredImage.url)
            assertThat(image?.url).isEqualTo(displayImage.url)
        }
    }

    @Test
    fun `pbc search results sort order and states are as required`() {
        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection",
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct4),
                state = ProductBasedCollectionState.DRAFT,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection draft",
            ),
        )

        val toBeArchivedPbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2, testProduct4),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection archived",
            ),
        )
        brandUser1.updateProductBasedCollection(toBeArchivedPbc.copy(state = ProductBasedCollectionState.ARCHIVED))

        val toBeDeletedPbc = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2, testProduct4),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                name = "brand1 collection deleted",
            ),
        )
        brandUser1.deleteProductBasedCollection(toBeDeletedPbc.token!!.toToken())

        val validQueryResults = brandUser1.searchProductBasedCollections("brand1")
        assertThat(validQueryResults).hasSize(3)

        assertThat(
            validQueryResults.map { it.state },
        ).containsExactly(
            ProductBasedCollectionState.PUBLISHED,
            ProductBasedCollectionState.DRAFT,
            ProductBasedCollectionState.ARCHIVED,
        )
    }

    @Test
    fun `brandLogoImage is set correctly on RetailerProductBasedCollectionResponse`() {
        val retailerUser = retailerUserTesterFactory.signUp()

        val productCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        fun getBrandLogoImageUrl(): String {
            return retailerUser.getRetailerProductBasedCollection(productCollection.token!!.toToken())
                .productCollection!!
                .brandLogoImage!!
                .url!!
        }

        // Logo image is not set, default back to the profile image
        assertThat(getBrandLogoImageUrl()).isEqualTo("https://cdn.faire.com/fastly/profile.jpg")

        val logoImageUrl = "https://cdn.faire.com/fastly/logo.jpg"
        adminUser.editBrand(testBrand1.token!!, Brand(logoImage = Image(url = logoImageUrl)))

        // Both profile and logo image are set, logo image takes priority
        assertThat(getBrandLogoImageUrl()).isEqualTo(logoImageUrl)
    }

    @Test
    fun `restricted products are filtered out`() {
        val spanishRetailer = retailerUserTesterFactory.create(country = Country.ESP)
        val frenchRetailer = retailerUserTesterFactory.create(country = Country.FRA)

        val coffeeProduct = productBuilderProvider.get()
            .setName("Coffee")
            .setTaxonomyType("Coffee Beans")
            .build(testBrand1)

        val productCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, coffeeProduct),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        // Make coffee illegal in Spain
        taxonomyRestrictionFixtures.createTaxonomyRestriction(
            taxonomyToken = adminUser.getTaxonomyTypes().types.single { it.name == "Coffee Beans" }.token!!,
            taxonomyName = "Coffee Beans",
            country = Country.ESP,
            feeMinor = 85_00L,
            feeCurrency = EUR,
            restrictedProductType = RestrictedProductType.FOOD,
            exemptedCountryGroup = EUROPE,
            isBlocked = true,
        )

        assertThat(
            spanishRetailer.getRetailerProductBasedCollection(productCollectionToken)
                .productTiles.map { it.product!!.token }.single(),
        ).isEqualTo(testProduct1.token)

        assertThat(
            frenchRetailer.getRetailerProductBasedCollection(productCollectionToken)
                .productTiles.map { it.product!!.token },
        ).containsExactlyInAnyOrder(testProduct1.token, coffeeProduct.token)
    }

    @Test
    fun `out of stock products are included`() {
        val retailerUser = retailerUserTesterFactory.create()

        val outOfStockProduct = productBuilderProvider.get()
            .setAvailableUnits(0)
            .setBackorderedUntilDate(clock.currentDateTime().plusWeeks(1).millis)
            .build(testBrand1)

        assertThat(outOfStockProduct.state).isEqualTo(Product.State.SALES_PAUSED)

        val productCollectionToken = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(outOfStockProduct),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        assertThat(
            retailerUser.getRetailerProductBasedCollection(productCollectionToken)
                .productTiles.map { it.product!!.token }.single(),
        ).isEqualTo(outOfStockProduct.token)
    }

    @Test
    fun `product tiles use immersive container style`() {
        val publishedCollection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1, testProduct2),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val retailerUser = retailerUserTesterFactory.create()
        with(retailerUser.getRetailerProductBasedCollection(publishedCollection.token!!.toToken())) {
            assertThat(productTiles).hasSize(2)
            assertThat(productTiles).allMatch { it.containerStyle == LeanProductTile.ContainerStyle.IMMERSIVE }
        }
    }

    @Test
    fun `creating a collection with another brand's image token is forbidden`() {
        // thumbnailImage1 was uploaded by brandUser1 (testBrand1) — brandUser2 must not be able to attach it
        assertThatThrownBy {
            brandUser2.createProductBasedCollection(
                productBasedCollectionUtils.createProductBasedCollectionProto(
                    items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser2.brandToken),
                    brandToken = brandUser2.brandToken,
                    thumbnailImage = thumbnailImage1,
                    state = ProductBasedCollectionState.DRAFT,
                ),
            )
        }.isForbidden()
    }

    @Test
    fun `creating a collection with another brand's banner image token is forbidden`() {
        // Main image belongs to brandUser2 (allowed); bannerImage belongs to brandUser1 (not allowed)
        assertThatThrownBy {
            brandUser2.createProductBasedCollection(
                productBasedCollectionUtils.createProductBasedCollectionProto(
                    items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser2.brandToken),
                    brandToken = brandUser2.brandToken,
                    thumbnailImage = thumbnailImage2,
                    state = ProductBasedCollectionState.DRAFT,
                ).copy(bannerImage = thumbnailImage1),
            )
        }.isForbidden()
    }

    @Test
    fun `updating a collection with another brand's image token is forbidden`() {
        val ownCollection = brandUser2.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser2.brandToken),
                brandToken = brandUser2.brandToken,
                thumbnailImage = thumbnailImage2,
                state = ProductBasedCollectionState.DRAFT,
            ),
        )

        assertThatThrownBy {
            brandUser2.updateProductBasedCollection(
                ownCollection.copy(image = thumbnailImage1),
            )
        }.isForbidden()
    }

    @Test
    fun `creating a collection with own image token succeeds and returns image url`() {
        val createdCollection = brandUser2.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser2.brandToken),
                brandToken = brandUser2.brandToken,
                thumbnailImage = thumbnailImage2,
                state = ProductBasedCollectionState.DRAFT,
            ),
        )
        assertThat(createdCollection.image?.url).isEqualTo(thumbnailImage2.url)
    }

    @Test
    fun `updating a collection with unchanged non-brand-owned image token succeeds`() {
        val adminImage = adminUser.uploadImage()
        val createdCollection = adminUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, testProduct1),
                brandToken = brandUser1.brandToken,
                thumbnailImage = adminImage,
                state = ProductBasedCollectionState.PUBLISHED,
            ),
        )

        assertThatCode {
            brandUser1.updateProductBasedCollection(
                createdCollection.copy(state = ProductBasedCollectionState.ARCHIVED),
            )
        }.doesNotThrowAnyException()
    }

    @Test
    fun `updating a collection by changing to a non-brand-owned image is forbidden`() {
        val adminImage = adminUser.uploadImage()
        val createdCollection = adminUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, testProduct1),
                brandToken = brandUser1.brandToken,
                thumbnailImage = adminImage,
                state = ProductBasedCollectionState.PUBLISHED,
            ),
        )
        val secondAdminImage = adminUser.uploadImage()

        assertThatThrownBy {
            brandUser1.updateProductBasedCollection(
                createdCollection.copy(image = secondAdminImage),
            )
        }.isForbidden("Image does not belong to this brand")
    }

    @Test
    fun `updating another brand's collection with its unchanged image token is forbidden`() {
        val brand2Product = productBuilderProvider.get().build(brandUser2.brandToken.toToken())
        val brand2Collection = brandUser2.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser2.brandToken, brand2Product),
                brandToken = brandUser2.brandToken,
                thumbnailImage = thumbnailImage2,
                state = ProductBasedCollectionState.DRAFT,
            ),
        )

        assertThatThrownBy {
            brandUser1.updateProductBasedCollection(
                brand2Collection.copy(brandToken = brandUser1.brandToken),
            )
        }.isForbidden()
    }

    @Test
    fun `admin without manage catalog products capability cannot create a brand collection`() {
        val adminImage = adminUser.uploadImage()
        adminUser.setCapabilities(setOf(CapabilityEnum.GENERAL_USER, CapabilityEnum.DEFAULT_EMPLOYEE))

        assertThatThrownBy {
            adminUser.createProductBasedCollection(
                productBasedCollectionUtils.createProductBasedCollectionProto(
                    items = productBasedCollectionUtils.createProductBasedCollectionItems(
                        brandUser1.brandToken,
                        testProduct1,
                    ),
                    brandToken = brandUser1.brandToken,
                    thumbnailImage = adminImage,
                    state = ProductBasedCollectionState.DRAFT,
                ),
            )
        }.isForbidden()
    }

    @Test
    fun `admin without read catalog products capability cannot read a brand collection`() {
        val collection = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(brandUser1.brandToken, testProduct1),
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
                state = ProductBasedCollectionState.DRAFT,
            ),
        )
        adminUser.setCapabilities(setOf(CapabilityEnum.GENERAL_USER, CapabilityEnum.DEFAULT_EMPLOYEE))

        assertThatThrownBy {
            adminUser.getBrandProductBasedCollection(collection.token!!.toToken())
        }.isForbidden()
    }

    private fun assertCancellationRecorded(
        promoCollectionToken: Token<BRAND_PROMO_COLLECTION>,
        expectedEndAtMillis: Long,
    ) {
        val collectionEdit = transactor.callPrimaryReadOnly {
            BrandPromoCollectionEditTestQueries.findByCollectionToken(it, promoCollectionToken)
        }.single()
        assertThat(collectionEdit.oldState).isEqualTo(BrandPromoCollection.State.ACTIVE)
        assertThat(collectionEdit.newState).isEqualTo(BrandPromoCollection.State.CANCELED)
        assertThat(collectionEdit.oldEndAt).isNull()
        assertThat(collectionEdit.newEndAt?.millis).isEqualTo(expectedEndAtMillis)
    }
}
