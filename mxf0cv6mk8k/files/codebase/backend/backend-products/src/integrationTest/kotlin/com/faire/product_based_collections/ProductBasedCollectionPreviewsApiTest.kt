package com.faire.product_based_collections

import com.faire.brand.BrandQueries
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.uploadImage
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.languages.Language
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private data class ProductBasedCollectionPreviewsTestScenario(
    val brand: Brand,
    val brandUser: BrandUserTester,
    val products: List<Product>,
    val thumbnailImage: Image,
    val retailerUser: RetailerUserTester,
    val englishRetailerUser: RetailerUserTester,
    val frenchRetailerUser: RetailerUserTester,
) : TestScenario {
    @Singleton
    class Factory @Inject private constructor(
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
    ) : TestScenarioFactory<ProductBasedCollectionPreviewsTestScenario>() {
        override fun create(): ProductBasedCollectionPreviewsTestScenario {
            val brand = brandBuilderProvider.get().build()
            val brandUser = brandUserTesterFactory.signUp(brand.token!!)
            val products = (1..5).map { index ->
                productBuilderProvider.get()
                    .setName("Preview Test Product $index")
                    .build(brand)
            }
            val thumbnailImage = brandUser.uploadImage()

            return ProductBasedCollectionPreviewsTestScenario(
                brand = brand,
                brandUser = brandUser,
                products = products,
                thumbnailImage = thumbnailImage,
                retailerUser = retailerUserTesterFactory.signUp(),
                englishRetailerUser = retailerUserTesterFactory.signUp(language = Language.ENG),
                frenchRetailerUser = retailerUserTesterFactory.signUp(language = Language.FRA),
            )
        }
    }
}

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionPreviewsApiTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var productBasedCollectionPreviewsTestScenarioFactory: ProductBasedCollectionPreviewsTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var products: List<Product>
    private lateinit var retailerUser: RetailerUserTester
    private lateinit var englishRetailerUser: RetailerUserTester
    private lateinit var frenchRetailerUser: RetailerUserTester

    private lateinit var thumbnailImage1: Image

    @Before
    fun setup() {
        val scenario = testScenarioRunner.setup(productBasedCollectionPreviewsTestScenarioFactory)
        brand = scenario.brand
        brandUser = scenario.brandUser
        products = scenario.products
        retailerUser = scenario.retailerUser
        englishRetailerUser = scenario.englishRetailerUser
        frenchRetailerUser = scenario.frenchRetailerUser
        thumbnailImage1 = scenario.thumbnailImage
    }

    @Test
    fun `batch fetch collection previews for retailers and brands`() {
        val brand1ThumbnailImage2 = brandUser.uploadImage()

        // Create multiple collections with specific names, descriptions, and images
        val publishedCollection1 = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[0]),
                brandToken = brandUser.brandToken,
                thumbnailImage = thumbnailImage1,
                state = ProductBasedCollectionState.PUBLISHED,
                name = "Summer Collection 2024",
                description = "Beautiful summer items for your store",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val publishedCollection2 = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[1]),
                brandToken = brandUser.brandToken,
                thumbnailImage = brand1ThumbnailImage2,
                state = ProductBasedCollectionState.PUBLISHED,
                name = "Winter Essentials",
                description = "Cozy winter products to warm your customers",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        val draftCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[2]),
                brandToken = brandUser.brandToken,
                thumbnailImage = thumbnailImage1,
                state = ProductBasedCollectionState.DRAFT,
                name = "Draft Collection",
                description = "This is a draft collection",
            ),
        ).token!!.toToken<PRODUCT_BASED_COLLECTION>()

        // Retailer can fetch all collections (published ones are available, draft ones are unavailable)
        val retailerPreviews = retailerUser.getProductBasedCollectionPreviews(
            brandUser.brandToken,
            publishedCollection1,
            publishedCollection2,
            draftCollection,
        )
        assertThat(retailerPreviews.collectionPreviews).hasSize(3)
        val returnedTokens = retailerPreviews.collectionPreviews.map { it.token }
        assertThat(returnedTokens).containsExactlyInAnyOrder(
            publishedCollection1.toString(),
            publishedCollection2.toString(),
            draftCollection.toString(),
        )

        // Verify preview fields for first published collection
        val preview1 = retailerPreviews.collectionPreviews.single { it.token == publishedCollection1.toString() }
        val preview1Image = preview1.image!!
        with(preview1) {
            assertThat(brandToken).isEqualTo(brandUser.brandToken.toString())
            assertThat(name).isEqualTo("Summer Collection 2024")
            assertThat(description).isEqualTo("Beautiful summer items for your store")
            assertThat(preview1Image.url).isEqualTo(thumbnailImage1.url)
            assertThat(unavailable).isFalse()
        }

        // Verify preview fields for second published collection
        val preview2 = retailerPreviews.collectionPreviews.single { it.token == publishedCollection2.toString() }
        val preview2Image = preview2.image!!
        with(preview2) {
            assertThat(brandToken).isEqualTo(brandUser.brandToken.toString())
            assertThat(name).isEqualTo("Winter Essentials")
            assertThat(description).isEqualTo("Cozy winter products to warm your customers")
            assertThat(preview2Image.url).isEqualTo(brand1ThumbnailImage2.url)
            assertThat(unavailable).isFalse()
        }

        // Verify draft collection has unavailable field set
        val draftPreview = retailerPreviews.collectionPreviews.single { it.token == draftCollection.toString() }
        with(draftPreview) {
            assertThat(unavailable).isTrue()
            assertThat(name).isEqualTo("Unavailable collection")
            assertThat(description).isEqualTo("This collection is no longer available or has been removed.")
            assertThat(image).isNull()
        }

        // Brand can also fetch all collections (same view as retailer)
        val brandPreviews = brandUser.getProductBasedCollectionPreviews(
            brandUser.brandToken,
            publishedCollection1,
            publishedCollection2,
            draftCollection,
        )
        assertThat(brandPreviews.collectionPreviews).hasSize(3)
        assertThat(brandPreviews.collectionPreviews.map { it.token })
            .containsExactlyInAnyOrder(
                publishedCollection1.toString(),
                publishedCollection2.toString(),
                draftCollection.toString(),
            )

        // Verify brand sees the same data as retailer
        val brandPreview1 = brandPreviews.collectionPreviews.single { it.token == publishedCollection1.toString() }
        val brandPreview1Image = brandPreview1.image!!
        with(brandPreview1) {
            assertThat(name).isEqualTo("Summer Collection 2024")
            assertThat(description).isEqualTo("Beautiful summer items for your store")
            assertThat(brandPreview1Image.url).isEqualTo(thumbnailImage1.url)
            assertThat(unavailable).isFalse()
        }

        // Verify brand sees draft as unavailable
        val brandDraftPreview = brandPreviews.collectionPreviews.single { it.token == draftCollection.toString() }
        with(brandDraftPreview) {
            assertThat(unavailable).isTrue()
            assertThat(name).isEqualTo("Unavailable collection")
        }

        // Empty request returns empty response
        val emptyPreviews = retailerUser.getProductBasedCollectionPreviews(brandUser.brandToken)
        assertThat(emptyPreviews.collectionPreviews).isEmpty()
    }

    @Test
    fun `unavailable collections have unavailable field set`() {
        // Create published collection (available)
        val publishedCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[0]),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Published Collection",
                description = "This is published",
            ),
        )

        // Create draft collection (unavailable)
        val draftCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[1]),
                state = ProductBasedCollectionState.DRAFT,
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Draft Collection",
                description = "This is a draft",
            ),
        )

        // Create and archive a collection (unavailable)
        val archivedCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[2]),
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Archived Collection",
                description = "This will be archived",
            ),
        )
        brandUser.updateProductBasedCollection(
            archivedCollection.copy(state = ProductBasedCollectionState.ARCHIVED),
        )

        // Fetch all collection previews
        val response = englishRetailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            publishedCollection.token!!.toToken<PRODUCT_BASED_COLLECTION>(),
            draftCollection.token!!.toToken<PRODUCT_BASED_COLLECTION>(),
            archivedCollection.token!!.toToken<PRODUCT_BASED_COLLECTION>(),
        )

        // Verify all three collections are returned
        assertThat(response.collectionPreviews).hasSize(3)
        val previewsByToken = response.collectionPreviews.associateBy { it.token }

        // Verify published collection
        val publishedPreview = previewsByToken.getValue(publishedCollection.token!!)
        val publishedPreviewImage = publishedPreview.image!!
        with(publishedPreview) {
            assertThat(unavailable).isFalse()
            assertThat(name).isEqualTo("Published Collection")
            assertThat(description).isEqualTo("This is published")
            assertThat(publishedPreviewImage.url).isNotBlank()
        }

        // Verify draft collection
        val draftPreview = previewsByToken.getValue(draftCollection.token!!)
        with(draftPreview) {
            assertThat(unavailable).isTrue()
            assertThat(name).isEqualTo("Unavailable collection")
            assertThat(description).isEqualTo("This collection is no longer available or has been removed.")
            assertThat(image).isNull()
        }

        // Verify archived collection
        val archivedPreview = previewsByToken.getValue(archivedCollection.token!!)
        with(archivedPreview) {
            assertThat(unavailable).isTrue()
            assertThat(name).isEqualTo("Unavailable collection")
            assertThat(description).isEqualTo("This collection is no longer available or has been removed.")
            assertThat(image).isNull()
        }
    }

    @Test
    fun `published collections of an inactive brand are unavailable to non-owners`() {
        val collection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[0]),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Pre-launch Collection",
                description = "Not public yet",
            ),
        )
        transactor.callPrimary { session ->
            BrandQueries.findByToken(session, brand.token!!).active = false
        }

        val retailerPreview = retailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            collection.token!!.toToken(),
        ).collectionPreviews.single()
        with(retailerPreview) {
            assertThat(token).isEqualTo(collection.token)
            assertThat(unavailable).isTrue()
            assertThat(name).isEqualTo("Unavailable collection")
            assertThat(description).isEqualTo("This collection is no longer available or has been removed.")
            assertThat(image).isNull()
        }

        val brandPreview = brandUser.getProductBasedCollectionPreviews(
            brand.token!!,
            collection.token!!.toToken(),
        ).collectionPreviews.single()
        with(brandPreview) {
            assertThat(unavailable).isFalse()
            assertThat(name).isEqualTo("Pre-launch Collection")
        }
    }

    @Test
    fun `unavailable collections return localized strings`() {
        // Create an archived collection (unavailable)
        val archivedCollection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = products.take(2),
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "Original Name",
                description = "Original description",
            ),
        )
        brandUser.updateProductBasedCollection(
            archivedCollection.copy(state = ProductBasedCollectionState.ARCHIVED),
        )

        // Fetch collection previews
        val response = frenchRetailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            archivedCollection.token!!.toToken(),
        )

        // Verify unavailable collection has localized French strings
        assertThat(response.collectionPreviews).hasSize(1)
        val preview = response.collectionPreviews.first()
        assertThat(preview.unavailable).isTrue()

        // French translation should match what StringTranslator returns
        val expectedFrenchName = stringTranslator.get(LocaleKey.FRENCH, "product_based_collections.unavailable.name")
        val expectedFrenchDescription = stringTranslator.get(
            LocaleKey.FRENCH,
            "product_based_collections.unavailable.description",
        )

        with(preview) {
            assertThat(name).isEqualTo(expectedFrenchName)
            assertThat(description).isEqualTo(expectedFrenchDescription)
            assertThat(image).isNull()
        }
    }

    @Test
    fun `published collections return localized name and description`() {
        // Create a published collection with English name and description
        val collection = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = products.take(2),
                brandToken = brand.token!!,
                thumbnailImage = brandUser.uploadImage(),
                name = "English Collection Name",
                description = "English collection description",
                state = ProductBasedCollectionState.PUBLISHED,
            ),
        )

        val frenchName = "Nom de la collection en français"
        val frenchDescription = "Description de la collection en français"
        transactor.callPrimary { session ->
            val dbCollection = ProductBasedCollectionQueries.findByToken(session, collection.token!!.toToken())
            dbCollection.setName(session, frenchName, LocaleKey.FRENCH)
            dbCollection.setDescription(session, frenchDescription, LocaleKey.FRENCH)
            session.update(dbCollection)
        }

        val response = frenchRetailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            collection.token!!.toToken(),
        )

        assertThat(response.collectionPreviews).hasSize(1)
        val preview = response.collectionPreviews.first()
        with(preview) {
            assertThat(name).isEqualTo(frenchName)
            assertThat(description).isEqualTo(frenchDescription)
        }

        val englishResponse = englishRetailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            collection.token!!.toToken(),
        )

        val englishPreview = englishResponse.collectionPreviews.first()
        with(englishPreview) {
            assertThat(name).isEqualTo("English Collection Name")
            assertThat(description).isEqualTo("English collection description")
        }
    }

    @Test
    fun `collection previews are returned in the same order as requested`() {
        // Create 5 published collections
        val collections = (1..5).map { i ->
            brandUser.createProductBasedCollection(
                productBasedCollectionUtils.createProductBasedCollectionProto(
                    products = listOf(products[i - 1]),
                    state = ProductBasedCollectionState.PUBLISHED,
                    brandToken = brand.token!!,
                    thumbnailImage = brandUser.uploadImage(),
                    name = "Collection $i",
                    description = "Collection number $i",
                ),
            ).token!!.toToken<PRODUCT_BASED_COLLECTION>()
        }

        // Request collections in specific order: 3, 1, 5, 2, 4
        val requestOrder1 = listOf(collections[2], collections[0], collections[4], collections[1], collections[3])
        val response = retailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            *requestOrder1.toTypedArray(),
        )

        // Verify collections are returned in the same order
        assertThat(response.collectionPreviews).hasSize(5)
        val returnedTokens = response.collectionPreviews.map { it.token }
        assertThat(returnedTokens).containsExactly(
            collections[2].toString(),
            collections[0].toString(),
            collections[4].toString(),
            collections[1].toString(),
            collections[3].toString(),
        )

        // Request in different order: 5, 4, 3, 2, 1
        val requestOrder2 = collections.reversed()
        val response2 = retailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            *requestOrder2.toTypedArray(),
        )

        // Verify collections are returned in the new order
        assertThat(response2.collectionPreviews).hasSize(5)
        val returnedTokens2 = response2.collectionPreviews.map { it.token }
        assertThat(returnedTokens2).containsExactly(
            collections[4].toString(),
            collections[3].toString(),
            collections[2].toString(),
            collections[1].toString(),
            collections[0].toString(),
        )
    }

    @Test
    fun `collection preview uses promo display product image when available`() {
        // Create two collections:
        // 1. Collection with promo (should show display product image from promo metadata)
        // 2. Collection without promo (should show collection's featured image)

        // Upload separate images for collection featured image and display product
        val collectionFeaturedImage = brandUser.uploadImage()
        val displayProductImage = brandUser.uploadImage()

        // Create collection with promo, using the display product image in the promo
        val collectionWithPromo = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                items = productBasedCollectionUtils.createProductBasedCollectionItems(brand.token!!, products[0]),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brand.token!!,
                thumbnailImage = collectionFeaturedImage,
                productBasedCollectionPromos = listOf(
                    productBasedCollectionUtils.createDefaultPbcDisplayPromoProto(displayProductImage),
                ),
            ),
        )

        // Create collection without promo
        val featuredImage2 = brandUser.uploadImage()
        val collectionWithoutPromo = brandUser.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(products[1]),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brand.token!!,
                thumbnailImage = featuredImage2,
            ),
        )

        // Fetch previews for both collections
        val response = retailerUser.getProductBasedCollectionPreviews(
            brand.token!!,
            collectionWithPromo.token!!.toToken(),
            collectionWithoutPromo.token!!.toToken(),
        )

        assertThat(response.collectionPreviews).hasSize(2)

        // Verify collection with promo uses display product image (not the collection's featured image)
        val promoCollectionPreview = response.collectionPreviews.first { it.token == collectionWithPromo.token }
        val promoCollectionImage = promoCollectionPreview.image!!
        with(promoCollectionPreview) {
            assertThat(promoCollectionImage.url).isEqualTo(displayProductImage.url)
            assertThat(promoCollectionImage.url).isNotEqualTo(collectionFeaturedImage.url)
        }

        // Verify collection without promo uses featured image
        val regularCollectionPreview = response.collectionPreviews.first { it.token == collectionWithoutPromo.token }
        val regularCollectionImage = regularCollectionPreview.image!!
        with(regularCollectionPreview) {
            assertThat(regularCollectionImage.url).isEqualTo(featuredImage2.url)
        }
    }
}
