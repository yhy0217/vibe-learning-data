package com.faire.catalogs.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class HandleBrandEventsLifecycleAfterStateChangeListenerTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var gson: Gson

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)

        taxonomyTypeTestUtils.createTaxonomiesForTest()
    }

    @Test
    @RunJobs
    fun `create and update product lifecycle state triggers product state change events`() {
        val product = productBuilderProvider.get()
            .setLifecycleState(Product.LifecycleState.DRAFT)
            .setTaxonomyType("Fake Taxonomy")
            .build(brand)

        assertThat(eventBus.takeEvents<ProductLifecycleStateChangeEvent>()).singleElement()
            .satisfies { event ->
                assertThat(event.productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
                assertThat(event.brandToken).isEqualTo(brandUser.getBrandToken())
                assertThat(event.lifecycleState).isEqualTo(Product.LifecycleState.DRAFT)
                assertThat(event.actionUserContext.currentSessionData).isNull() // null from product builder
                assertEmbeddedProductEvent(
                    event = event,
                    expectedLifecycleState = Product.LifecycleState.DRAFT,
                    expectedState = Product.State.NOT_FOR_SALE,
                    expectedIsCustomProduct = false,
                )
            }

        brandUser.updateProduct(
            product.copy(
                lifecycleState = Product.LifecycleState.PUBLISHED,
                state = Product.State.FOR_SALE,
            ),
        )

        assertThat(eventBus.takeEvents<ProductLifecycleStateChangeEvent>()).singleElement()
            .satisfies { event ->
                assertThat(event.productToken).isEqualTo(product.token!!.toToken<PRODUCT>())
                assertThat(event.brandToken).isEqualTo(brandUser.getBrandToken())
                assertThat(event.lifecycleState).isEqualTo(Product.LifecycleState.PUBLISHED)
                assertThat(event.actionUserContext.currentSessionData?.userToken)
                    .isEqualTo(brandUser.basicUser.token!!.toToken<USER>())
                assertEmbeddedProductEvent(
                    event = event,
                    expectedLifecycleState = Product.LifecycleState.PUBLISHED,
                    expectedState = Product.State.FOR_SALE,
                    expectedIsCustomProduct = false,
                )
            }
    }

    private fun assertEmbeddedProductEvent(
        event: ProductLifecycleStateChangeEvent,
        expectedLifecycleState: Product.LifecycleState,
        expectedState: Product.State,
        expectedIsCustomProduct: Boolean,
    ) {
        val productEventJson = event.productEventJson
        assertThat(productEventJson).isNotNull()
        val productEvent = gson.fromJson(productEventJson, ProductEvent::class.java)
        assertThat(productEvent.token).isEqualTo(event.productToken)
        assertThat(productEvent.brandToken).isEqualTo(event.brandToken)
        assertThat(productEvent.lifecycleState).isEqualTo(expectedLifecycleState)
        assertThat(productEvent.state).isEqualTo(expectedState)
        assertThat(event.isCustomProduct).isEqualTo(expectedIsCustomProduct)
        assertThat(productEvent.custom).isEqualTo(expectedIsCustomProduct)
    }
}
