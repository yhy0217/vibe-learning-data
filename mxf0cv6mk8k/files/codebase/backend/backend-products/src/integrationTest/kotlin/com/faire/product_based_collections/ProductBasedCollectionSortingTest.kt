package com.faire.product_based_collections

import com.faire.brand.getProductBasedCollectionMetadata
import com.faire.brand.getProductBasedCollectionMetadataPaginated
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionSortBy
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionSortingTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    private lateinit var testProduct1: Product
    private lateinit var testProduct2: Product
    private lateinit var testProduct3: Product
    private lateinit var testProduct4: Product
    private lateinit var testProduct5: Product
    private lateinit var brandUser1: BrandUserTester
    private lateinit var thumbnailImage1: Image

    @Before
    fun setup() {
        val brand = brandBuilderProvider.get().build()
        brandUser1 = brandUserTesterFactory.signUp(brandToken = brand.token!!)

        testProduct1 = productBuilderProvider.get().build(brand)
        testProduct2 = productBuilderProvider.get().build(brand)
        testProduct3 = productBuilderProvider.get().build(brand)
        testProduct4 = productBuilderProvider.get().build(brand)
        testProduct5 = productBuilderProvider.get().build(brand)

        thumbnailImage1 = brandUser1.uploadImage()
    }

    @Test
    fun `product based collections can be sorted A-Z`() {
        // Create collections with different names
        val collectionAlpha = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                name = "Alpha Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val collectionZebra = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2),
                name = "Zebra Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val collectionBeta = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct3),
                name = "Beta Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        // Get collections sorted A-Z
        val collectionsSortedAZ = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            sortBy = ProductBasedCollectionSortBy.A_TO_Z,
        )

        // Verify they are sorted alphabetically
        assertThat(collectionsSortedAZ.map { it.name })
            .containsExactly("Alpha Collection", "Beta Collection", "Zebra Collection")

        assertThat(collectionsSortedAZ.map { it.productBasedCollectionToken })
            .containsExactly(collectionAlpha.token, collectionBeta.token, collectionZebra.token)
    }

    @Test
    fun `product based collections can be sorted Z-A`() {
        // Create collections with different names
        val collectionAlpha = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                name = "Alpha Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val collectionZebra = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2),
                name = "Zebra Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val collectionBeta = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct3),
                name = "Beta Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        // Get collections sorted Z-A
        val collectionsSortedZA = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            sortBy = ProductBasedCollectionSortBy.Z_TO_A,
        )

        // Verify they are sorted reverse alphabetically
        assertThat(collectionsSortedZA.map { it.name })
            .containsExactly("Zebra Collection", "Beta Collection", "Alpha Collection")

        assertThat(collectionsSortedZA.map { it.productBasedCollectionToken })
            .containsExactly(collectionZebra.token, collectionBeta.token, collectionAlpha.token)
    }

    @Test
    fun `product based collections pagination with A-Z sorting works correctly`() {
        // Create 5 collections with alphabetically distinct names to test pagination
        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                name = "Apple Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2),
                name = "Banana Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct3),
                name = "Cherry Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct4),
                name = "Dragon Fruit Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct5),
                name = "Elderberry Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        // Fetch page 1 with page size 2, sorted A-Z
        val page1 = brandUser1.getProductBasedCollectionMetadataPaginated(
            brandToken = brandUser1.brandToken.toToken(),
            page = 1,
            pageSize = 2,
            sortBy = ProductBasedCollectionSortBy.A_TO_Z,
        )

        // Verify first page has the first 2 items alphabetically
        assertThat(page1.productBasedCollections.map { it.name })
            .containsExactly("Apple Collection", "Banana Collection")
        assertThat(page1.paginationData!!.pageNumber).isEqualTo(1)
        assertThat(page1.paginationData!!.pageSize).isEqualTo(2)
        assertThat(page1.paginationData!!.totalResults).isEqualTo(5)

        // Fetch page 2 with page size 2, sorted A-Z
        val page2 = brandUser1.getProductBasedCollectionMetadataPaginated(
            brandToken = brandUser1.brandToken.toToken(),
            page = 2,
            pageSize = 2,
            sortBy = ProductBasedCollectionSortBy.A_TO_Z,
        )

        // Verify second page has the next 2 items alphabetically
        assertThat(page2.productBasedCollections.map { it.name })
            .containsExactly("Cherry Collection", "Dragon Fruit Collection")
        assertThat(page2.paginationData!!.pageNumber).isEqualTo(2)

        // Fetch page 3 with page size 2, sorted A-Z
        val page3 = brandUser1.getProductBasedCollectionMetadataPaginated(
            brandToken = brandUser1.brandToken.toToken(),
            page = 3,
            pageSize = 2,
            sortBy = ProductBasedCollectionSortBy.A_TO_Z,
        )

        // Verify third page has the last item
        assertThat(page3.productBasedCollections.map { it.name })
            .containsExactly("Elderberry Collection")
        assertThat(page3.paginationData!!.pageNumber).isEqualTo(3)
    }

    @Test
    fun `product based collections pagination with Z-A sorting works correctly`() {
        // Create 5 collections with alphabetically distinct names to test pagination
        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                name = "Apple Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2),
                name = "Banana Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct3),
                name = "Cherry Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct4),
                name = "Dragon Fruit Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct5),
                name = "Elderberry Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        // Fetch page 1 with page size 2, sorted Z-A
        val page1 = brandUser1.getProductBasedCollectionMetadataPaginated(
            brandToken = brandUser1.brandToken.toToken(),
            page = 1,
            pageSize = 2,
            sortBy = ProductBasedCollectionSortBy.Z_TO_A,
        )

        // Verify first page has the first 2 items reverse alphabetically
        assertThat(page1.productBasedCollections.map { it.name })
            .containsExactly("Elderberry Collection", "Dragon Fruit Collection")
        assertThat(page1.paginationData!!.pageNumber).isEqualTo(1)
        assertThat(page1.paginationData!!.pageSize).isEqualTo(2)
        assertThat(page1.paginationData!!.totalResults).isEqualTo(5)

        // Fetch page 2 with page size 2, sorted Z-A
        val page2 = brandUser1.getProductBasedCollectionMetadataPaginated(
            brandToken = brandUser1.brandToken.toToken(),
            page = 2,
            pageSize = 2,
            sortBy = ProductBasedCollectionSortBy.Z_TO_A,
        )

        // Verify second page has the next 2 items reverse alphabetically
        assertThat(page2.productBasedCollections.map { it.name })
            .containsExactly("Cherry Collection", "Banana Collection")
        assertThat(page2.paginationData!!.pageNumber).isEqualTo(2)

        // Fetch page 3 with page size 2, sorted Z-A
        val page3 = brandUser1.getProductBasedCollectionMetadataPaginated(
            brandToken = brandUser1.brandToken.toToken(),
            page = 3,
            pageSize = 2,
            sortBy = ProductBasedCollectionSortBy.Z_TO_A,
        )

        // Verify third page has the last item
        assertThat(page3.productBasedCollections.map { it.name })
            .containsExactly("Apple Collection")
        assertThat(page3.paginationData!!.pageNumber).isEqualTo(3)
    }

    @Test
    fun `product based collections can be sorted by last modified`() {
        val collectionGamma = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct3),
                name = "Alpha Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )
        clock.advance(1, TimeUnit.HOURS)

        val collectionBeta = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2),
                name = "Beta Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )
        clock.advance(1, TimeUnit.HOURS)

        val collectionAlpha = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                name = "Gamma Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val collections = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            sortBy = ProductBasedCollectionSortBy.LAST_MODIFIED,
        )

        assertThat(collections.map { it.productBasedCollectionToken })
            .containsExactly(collectionGamma.token, collectionBeta.token, collectionAlpha.token)

        clock.advance(1, TimeUnit.HOURS)

        // Update collectionAlpha again to give it the most recent updated_at time
        brandUser1.updateProductBasedCollection(
            collectionAlpha.copy(name = "Alpha Collection Updated"),
        )

        val collectionsSortedByLastModified = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            sortBy = ProductBasedCollectionSortBy.LAST_MODIFIED,
        )

        assertThat(collectionsSortedByLastModified.map { it.productBasedCollectionToken })
            .containsExactly(collectionAlpha.token, collectionGamma.token, collectionBeta.token)
    }

    @Test
    fun `product based collections can be filtered by name`() {
        // Create three collections with different names
        brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct1),
                name = "Alpha Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val collectionBeta = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct2),
                name = "Beta Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        val collectionGamma = brandUser1.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(testProduct3),
                name = "Gamma Collection",
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUser1.brandToken,
                thumbnailImage = thumbnailImage1,
            ),
        )

        // Filter by "Beta" - should only return Beta Collection
        val filteredBeta = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            query = "Beta",
        )

        assertThat(filteredBeta.map { it.name })
            .containsExactly("Beta Collection")
        assertThat(filteredBeta.map { it.productBasedCollectionToken })
            .containsExactly(collectionBeta.token)

        // Filter by "Beta Collection" (2 words) - should only return Beta Collection
        val filteredBetaCollection = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            query = "Beta Collection",
        )

        assertThat(filteredBetaCollection.map { it.name })
            .containsExactly("Beta Collection")
        assertThat(filteredBetaCollection.map { it.productBasedCollectionToken })
            .containsExactly(collectionBeta.token)

        // Filter by "Collection" - should return all three
        val filteredCollection = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            query = "Collection",
        )

        assertThat(filteredCollection.map { it.name })
            .containsExactlyInAnyOrder("Alpha Collection", "Beta Collection", "Gamma Collection")

        // Filter by "Gamma" - should only return Gamma Collection
        val filteredGamma = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            query = "Gamma",
        )

        assertThat(filteredGamma.map { it.name })
            .containsExactly("Gamma Collection")
        assertThat(filteredGamma.map { it.productBasedCollectionToken })
            .containsExactly(collectionGamma.token)

        // Filter by "Nonexistent" - should return empty list
        val filteredNonexistent = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            query = "Nonexistent",
        )

        assertThat(filteredNonexistent).isEmpty()

        // No filter - should return all three
        val unfiltered = brandUser1.getProductBasedCollectionMetadata(
            brandToken = brandUser1.brandToken.toToken(),
            query = null,
        )

        assertThat(unfiltered.map { it.name })
            .containsExactlyInAnyOrder("Alpha Collection", "Beta Collection", "Gamma Collection")
    }
}
