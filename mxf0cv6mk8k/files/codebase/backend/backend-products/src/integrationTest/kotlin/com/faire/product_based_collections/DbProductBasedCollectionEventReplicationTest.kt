package com.faire.product_based_collections

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.time.TestClock
import com.faire.events.response_filters.ProductTileImpressionRecordingTestFilter
import com.faire.images.uploadImage
import com.faire.prepack.ProductBasedCollectionTestUtils
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.ProductBasedCollectionState
import com.faire.proto.data.ProductBasedCollectionType
import com.faire.proto.data.UpdateProductBasedCollectionItemRequest
import com.faire.test.BrandBuilder
import com.faire.test.FaireBackendTestRule
import com.faire.test.FaireTestRule
import com.faire.test.RunJobs
import com.faire.test.ShareInjectorByFingerprint
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.CORE_COLLECTIONS)
@ShareInjectorByFingerprint
internal class DbProductBasedCollectionEventReplicationTest {
    @get:Rule
    val rule: FaireTestRule = FaireBackendTestRule.Builder()
        .withProductBasedCollectionsIntegrationTestModules()
        .build()

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productBasedCollectionUtils: ProductBasedCollectionTestUtils

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var productTileImpressionRecordingTestFilter: ProductTileImpressionRecordingTestFilter

    private lateinit var brandUserTester: BrandUserTester
    private lateinit var brandToken: Token<BRAND>

    private lateinit var product1: Product
    private lateinit var product2: Product
    private lateinit var product3: Product

    @Before
    fun setup() {
        val brand = brandBuilderProvider.get().create()

        brandToken = brand.token!!.toToken()
        brandUserTester = brandUserTesterFactory.create(brandToken)

        product1 = productBuilderProvider.get().build(brandToken)
        product2 = productBuilderProvider.get().build(brandToken)
        product3 = productBuilderProvider.get().build(brandToken)
    }

    @Test
    @RunJobs
    fun `creating a PBC publishes a replication event`() {
        var events = eventBus.takeEvents<ProductBasedCollectionEvent>()
        assertThat(events).isEmpty()

        val pbcResponse = brandUserTester.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProto(
                products = listOf(product1, product2, product3),
                state = ProductBasedCollectionState.PUBLISHED,
                thumbnailImage = brandUserTester.uploadImage(),
                brandToken = brandToken.id,
            ),
        )

        events = eventBus.takeEvents()
        assertThat(events).hasSize(1)

        with(events.single()) {
            assertThat(this.token.id).isEqualTo(pbcResponse.token)
            assertThat(this.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
            assertThat(this.type).isEqualTo(ProductBasedCollectionType.COLLECTION) // Collection is the default type
            assertThat(this.itemsV2)
                .extracting<String> { it.productToken }
                .containsExactlyInAnyOrder(product1.token!!, product2.token!!, product3.token!!)
            assertThat(this.promos).isEmpty()
            assertThat(this.brandToken).isEqualTo(brandToken)
        }

        // Remove product 2 from the collection
        val updateItemsResponse = brandUserTester.updateBrandProductBasedCollectionItems(
            updateRequest = UpdateProductBasedCollectionItemRequest(
                deletedItems = pbcResponse.items.filter { it.product!!.productToken!! == product2.token },
            ),
            productBasedCollectionToken = pbcResponse.token!!.toToken(),
        )

        assertThat(updateItemsResponse.items).hasSize(2)

        events = eventBus.takeEvents()
        assertThat(events).hasSize(1)
        with(events.single()) {
            assertThat(this.token.id).isEqualTo(pbcResponse.token)
            assertThat(this.itemsV2)
                .extracting<String> { it.productToken }
                .containsExactlyInAnyOrder(product1.token!!, product3.token!!)
        }
    }

    @Test
    @RunJobs
    fun `event publishes with PBC promo field`() {
        // We intentionally don't record impressions for freeDisplayProduct!!.tile
        productTileImpressionRecordingTestFilter.filterGloballyEnabled = false

        var events = eventBus.takeEvents<ProductBasedCollectionEvent>()
        assertThat(events).isEmpty()

        val pbcResponse = brandUserTester.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(product3),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandToken.id,
                thumbnailImage = brandUserTester.uploadImage(),
            ),
        )

        val pbcToken = pbcResponse.token!!.toToken<PRODUCT_BASED_COLLECTION>()

        events = eventBus.takeEvents()
        assertThat(events).hasSize(2)

        val pbcPromoResponse = pbcResponse.productBasedCollectionPromos.single()
        val displayProductToken = getDisplayProductToken(pbcToken)

        // First event is draft
        assertThat(events.first()).satisfies { pbcEvent ->
            assertThat(pbcEvent.token).isEqualTo(pbcToken)
            assertThat(pbcEvent.type).isEqualTo(ProductBasedCollectionType.COLLECTION) // Collection is the default type
            assertThat(pbcEvent.itemsV2.single().productToken).isEqualTo(product3.token!!)
            assertThat(pbcEvent.brandToken).isEqualTo(brandToken)

            assertThat(pbcEvent.state).isEqualTo(ProductBasedCollectionState.DRAFT)
            assertThat(pbcEvent.promos).isEmpty()
        }

        // Second event is published
        assertThat(events.last()).satisfies { pbcEvent ->
            assertThat(pbcEvent.token).isEqualTo(pbcToken)
            assertThat(pbcEvent.type).isEqualTo(ProductBasedCollectionType.COLLECTION) // Collection is the default type
            assertThat(pbcEvent.itemsV2.single().productToken).isEqualTo(product3.token!!)
            assertThat(pbcEvent.brandToken).isEqualTo(brandToken)

            assertThat(pbcEvent.state).isEqualTo(ProductBasedCollectionState.PUBLISHED)
            assertThat(pbcEvent.promos).singleElement().satisfies { promo ->
                assertThat(promo.token.id).isEqualTo(pbcPromoResponse.token!!)
                assertThat(promo.displayProductToken).isEqualTo(displayProductToken)
                assertThat(promo.type).isEqualTo(pbcPromoResponse.type!!)
                assertThat(promo.qualificationType).isEqualTo(pbcPromoResponse.qualificationType!!)
                assertThat(promo.minOrderAmount).isEqualToUSD(pbcPromoResponse.minimumOrderAmount!!.amountCents!!)
                assertThat(promo.minOrderQuantity).isNull()
                assertThat(promo.isActive).isTrue()
            }
        }
    }

    @Test
    @RunJobs
    fun `updating only a field within a child entity still emits an event`() {
        var events = eventBus.takeEvents<ProductBasedCollectionEvent>()
        assertThat(events).isEmpty()

        // Creating a promo
        var pbcResponse = brandUserTester.createProductBasedCollection(
            productBasedCollection = productBasedCollectionUtils.createProductBasedCollectionProtoWithFreeDisplay(
                products = listOf(product3),
                state = ProductBasedCollectionState.PUBLISHED,
                brandToken = brandToken.id,
                thumbnailImage = brandUserTester.uploadImage(),
            ),
        )

        assertThat(pbcResponse.productBasedCollectionPromos.single().isActive).isTrue()
        val pbcToken = pbcResponse.token!!.toToken<PRODUCT_BASED_COLLECTION>()

        events = eventBus.takeEvents()
        assertThat(events).hasSize(2)

        with(events.first()) {
            assertThat(this.token).isEqualTo(pbcToken)
            assertThat(this.promos).isEmpty()
        }

        with(events.last()) {
            assertThat(this.token).isEqualTo(pbcToken)
            assertThat(this.promos).singleElement().satisfies { promo ->
                assertThat(promo.isActive).isTrue()
            }
        }

        clock.advance(5, TimeUnit.MINUTES)

        // Update a promo field
        pbcResponse = brandUserTester.updateProductBasedCollection(
            productBasedCollection = pbcResponse.copy(
                productBasedCollectionPromos = listOf(
                    pbcResponse.productBasedCollectionPromos.single().copy(isActive = false),
                ),
            ),
        )

        assertThat(pbcResponse.productBasedCollectionPromos.single().isActive).isFalse()

        events = eventBus.takeEvents()
        assertThat(events).isNotEmpty()

        assertThat(events).allSatisfy { pbcEvent ->
            assertThat(pbcEvent.token).isEqualTo(pbcToken)
            assertThat(pbcEvent.promos).singleElement().satisfies { promo ->
                assertThat(promo.isActive).isFalse()
            }
        }
    }

    // The display product token is never actually exposed to the brand, so we have to get it from the retailer fetch
    private fun getDisplayProductToken(pbcToken: Token<PRODUCT_BASED_COLLECTION>): Token<PRODUCT> {
        val retailerUserTester = retailerUserTesterFactory.signUp()

        return retailerUserTester.getRetailerProductBasedCollection(pbcToken)
            .productCollection!!.activeDisplayPromo!!
            .freeDisplayProduct!!
            .tile!!.product!!.token!!.toToken()
    }
}
