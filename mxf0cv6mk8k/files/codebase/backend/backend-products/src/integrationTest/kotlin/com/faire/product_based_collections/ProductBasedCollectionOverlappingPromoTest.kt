package com.faire.product_based_collections

import com.faire.address.GeoConstraints
import com.faire.brand.promos.BrandPromoCollectionQueries
import com.faire.brand.promos.cancelPromoCollection
import com.faire.brand.promos.createProductBasedCollectionPromoCollection
import com.faire.brand.promos.createProductPromo
import com.faire.brand.promos.createPromoCollection
import com.faire.brand.promos.deletePromoCollection
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION_PROMO
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.persistence.Transactor
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.proto.data.BrandPromo
import com.faire.proto.data.BrandPromoCollection
import com.faire.proto.data.PbcOverlappingPromotionsResponse
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollection
import com.faire.proto.data.ProductBasedCollectionPromo
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.UUID

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class ProductBasedCollectionOverlappingPromoTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var product1: Product
    private lateinit var product2: Product
    private lateinit var product3: Product

    @Before
    fun setUp() {
        val brandWithNoPromos = brandBuilderProvider.get().build()
        brandUserTester = brandUserTesterFactory.signUp(brandWithNoPromos.token!!)
        val brandToken = brandUserTester.brandToken.toToken<BRAND>()
        product1 = productBuilderProvider.get().build(brandToken)
        product2 = productBuilderProvider.get().build(brandToken)
        product3 = productBuilderProvider.get().build(brandToken)
    }

    @Test
    fun `has no overlapping product, should not return`() {
        val collectionProducts = listOf(product1, product2, product3)
        createPbc(products = collectionProducts)

        val result = brandUserTester.getPbcOverlappingPromos()
        assertThat(result.pbcToOverlappingPromotions).isEmpty()
    }

    @Test
    fun `has no overlapping promo, should not return`() {
        val collectionProducts = listOf(product1)
        createPbc(products = collectionProducts)

        brandUserTester.createProductPromo(
            product2.token!!,
            discountBps = 15_00L,
        )

        val result = brandUserTester.getPbcOverlappingPromos()
        assertThat(result.pbcToOverlappingPromotions).isEmpty()
    }

    @Test
    fun `overlap with inactive bpc, should not return`() {
        val collectionProducts = listOf(product1, product2, product3)
        createPbc(products = collectionProducts)

        var cancelledBpc = createPromoCollection(collectionProducts)
        cancelledBpc = brandUserTester.cancelPromoCollection(cancelledBpc.token!!, cancelledBpc.promos)
        assertThat(cancelledBpc.state).isEqualTo(BrandPromoCollection.State.CANCELED)

        val deletedBpc = createPromoCollection(collectionProducts, startAt = clock.currentDateTime().plusDays(1))
        val deleted = brandUserTester.deletePromoCollection(deletedBpc.token!!)
        assertThat(deleted).isTrue()

        val expiredBpc = createPromoCollection(collectionProducts)
        transactor.callPrimary { session ->
            val dbBpc = BrandPromoCollectionQueries.findByToken(session, expiredBpc.token!!)
            dbBpc.setState(session, BrandPromoCollection.State.EXPIRED)
        }

        val result = brandUserTester.getPbcOverlappingPromos()
        assertThat(result.pbcToOverlappingPromotions).isEmpty()
    }

    @Test
    fun `has overlapping active promo, should return`() {
        val collectionProducts = listOf(product1)
        val pbc = createPbc(products = collectionProducts)

        val promoCollection = createPromoCollection(collectionProducts)

        val result = brandUserTester.getPbcOverlappingPromos()
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc.token!!.toToken(),
            promoTokens = listOf(promoCollection).map { it.token!!.toToken() },
        )
    }

    @Test
    fun `has overlapping pending promo, should return`() {
        val collectionProducts = listOf(product1)
        val pbc = createPbc(products = collectionProducts)

        val promoCollection = createPromoCollection(collectionProducts, startAt = clock.currentDateTime().plusDays(1))
        assertThat(promoCollection.state).isEqualTo(BrandPromoCollection.State.PENDING)

        val result = brandUserTester.getPbcOverlappingPromos()
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc.token!!.toToken(),
            promoTokens = listOf(promoCollection).map { it.token!!.toToken() },
        )
    }

    @Test
    fun `inactive PBCs will be ignored`() {
        val collectionProducts = listOf(product1, product2, product3)

        val archivedPbc = createPbc(products = collectionProducts)
        updatePbcState(archivedPbc, ProductBasedCollectionState.ARCHIVED)

        val deletedPbc = createPbc(products = collectionProducts)
        brandUserTester.deleteProductBasedCollection(deletedPbc.token!!.toToken())

        val draftPbc = createPbc(products = collectionProducts, state = ProductBasedCollectionState.DRAFT)
        assertThat(draftPbc.state).isEqualTo(ProductBasedCollectionState.DRAFT)

        createPromoCollection(collectionProducts)
        val result = brandUserTester.getPbcOverlappingPromos()
        assertThat(result.pbcToOverlappingPromotions).isEmpty()
    }

    @Test
    fun `collection has multiple overlapping active promos, should return multiple`() {
        val collectionProducts = listOf(product1, product2)

        val pbc = createPbc(products = collectionProducts)

        val promoCollection1 = createPromoCollection(listOf(product1))
        val promoCollection2 = createPromoCollection(listOf(product2))

        val result = brandUserTester.getPbcOverlappingPromos()
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc.token!!.toToken(),
            promoTokens = listOf(promoCollection1, promoCollection2)
                .map { it.token!!.toToken() },
        )
    }

    @Test
    fun `has multiple overlapping promos on collections, should return all collections`() {
        val pbc1 = createPbc(products = listOf(product1, product3))
        val pbc2 = createPbc(products = listOf(product1, product2))

        val promoCollection1 = createPromoCollection(listOf(product1))
        val promoCollection2 = createPromoCollection(listOf(product2))
        val promoCollection3 = createPromoCollection(listOf(product3))

        val result = brandUserTester.getPbcOverlappingPromos()
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc1.token!!.toToken(),
            promoTokens = listOf(promoCollection1, promoCollection3)
                .map { it.token!!.toToken() },
        )
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc2.token!!.toToken(),
            promoTokens = listOf(promoCollection1, promoCollection2)
                .map { it.token!!.toToken() },
        )
    }

    @Test
    fun `found multiple product belonging to the same promo, should return once`() {
        val collectionProducts = listOf(product1, product2)

        val pbc = createPbc(products = collectionProducts)

        val promoCollection = createPromoCollection(collectionProducts)
        val result = brandUserTester.getPbcOverlappingPromos()
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc.token!!.toToken(),
            promoTokens = listOf(promoCollection)
                .map { it.token!!.toToken() },
        )
    }

    @Test
    fun `free display collection, should exclude freeDisplay product`() {
        val thumbnailImage = brandUserTester.uploadImage()

        val pbcWithFreeDisplay = brandUserTester.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(product1),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandUserTester.brandToken,
                thumbnailImage = thumbnailImage,
            ),
        )

        assertThat(pbcWithFreeDisplay.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
        val pbcPromo = pbcWithFreeDisplay.productBasedCollectionPromos.single()

        with(pbcPromo) {
            assertThat(token).isNotNull()
            assertThat(token!!.toToken<PRODUCT_BASED_COLLECTION_PROMO>()).isNotNull()
            assertThat(type).isEqualTo(ProductBasedCollectionPromo.Type.FREE_DISPLAY)
            assertThat(isActive).isTrue()
        }

        val result = brandUserTester.getPbcOverlappingPromos()
        assertThat(result.pbcToOverlappingPromotions).isEmpty()
    }

    @Test
    fun `collection with active promotion should be excluded in the result`() {
        val collectionProducts = listOf(product1, product2)

        val pbc1 = createPbc(products = collectionProducts)
        val pbc2 = createPbc(products = collectionProducts)

        val collectionPromo = brandUserTester.createProductBasedCollectionPromoCollection(
            endAt = null,
            discountBps = 10_00L,
            productBasedCollectionToken = pbc1.token!!.toToken(),
            geoConstraintsAvailableIn = listOf(GeoConstraints.USA_GEOCONSTRAINT),
        )

        val result = brandUserTester.getPbcOverlappingPromos()
        assertThat(result.pbcToOverlappingPromotions).doesNotContainKey(pbc1.token!!)
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc2.token!!.toToken(),
            promoTokens = listOf(collectionPromo)
                .map { it.token!!.toToken() },
        )
    }

    @Test
    fun `non-active promo collection, should not impact overlapping check`() {
        val collectionProducts = listOf(product1, product2)

        val pbc = createPbc(products = collectionProducts)
        val deletedCollectionPromo = brandUserTester.createProductBasedCollectionPromoCollection(
            startAt = clock.currentDateTime().plusDays(1),
            endAt = null,
            discountBps = 10_00L,
            productBasedCollectionToken = pbc.token!!.toToken(),
            geoConstraintsAvailableIn = listOf(GeoConstraints.USA_GEOCONSTRAINT),
        )
        brandUserTester.deletePromoCollection(deletedCollectionPromo.token!!)
        val promoCollection = createPromoCollection(collectionProducts)

        val result = brandUserTester.getPbcOverlappingPromos()
        validateOverlappingPromos(
            response = result,
            pbcToken = pbc.token!!.toToken(),
            promoTokens = listOf(promoCollection)
                .map { it.token!!.toToken() },
        )
    }

    private fun createPbc(
        products: List<Product>,
        state: ProductBasedCollectionState = ProductBasedCollectionState.PUBLISHED,
    ): ProductBasedCollection {
        val thumbnailImage = brandUserTester.uploadImage()

        return brandUserTester.createProductBasedCollection(
            productBasedCollectionUtils.createProductBasedCollectionProto(
                products = products,
                state = state,
                brandToken = brandUserTester.brandToken,
                thumbnailImage = thumbnailImage,
            ),
        )
    }

    private fun updatePbcState(
        pbc: ProductBasedCollection,
        state: ProductBasedCollectionState,
    ): ProductBasedCollection {
        val updatedPbc = pbc.copy(
            state = state,
        )

        val result = brandUserTester.updateProductBasedCollection(updatedPbc)
        assertThat(result.state).isEqualTo(state)

        return result
    }

    private fun createPromoCollection(
        products: List<Product>,
        startAt: DateTime = clock.currentDateTime(),
    ): BrandPromoCollection {
        val endAt = startAt.plusDays(14)

        return brandUserTester.createPromoCollection(
            type = BrandPromoCollection.Type.PRODUCT,
            code = UUID.randomUUID().toString().take(10),
            startAt = startAt,
            endAt = endAt,
            childPromos = products.map { product ->
                BrandPromo(
                    productToken = product.token!!,
                    discountBps = 15_00L,
                    freeShipping = false,
                    countriesAvailableIn = listOf(),
                    geoConstraintsAvailableIn = listOf(),
                )
            },
        )
    }

    private fun validateOverlappingPromos(
        response: PbcOverlappingPromotionsResponse,
        pbcToken: Token<PRODUCT_BASED_COLLECTION>,
        promoTokens: List<Token<BRAND_PROMO_COLLECTION>>,
    ) {
        assertThat(response.pbcToOverlappingPromotions).containsKey(pbcToken.id)
        val overlappingPromos = response.pbcToOverlappingPromotions.getValue(pbcToken.id).bpcTokens
        assertThat(overlappingPromos)
            .hasSize(promoTokens.size)
            .containsAll(promoTokens.map { it.id })
    }
}
