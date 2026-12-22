package com.faire.carts.issues

import com.faire.brands.BrandEvent
import com.faire.carts.CartSetting.ENABLE_CART_ITEM_ISSUE_PRICE_SHADOW_LOOKUP
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.metrics.CartItemIssueDbCostMetric
import com.faire.carts.metrics.CartItemIssueDbCostStage
import com.faire.carts.metrics.CartItemIssuePipelineMetric
import com.faire.carts.metrics.CartItemIssuePipelineStage
import com.faire.carts.persistence.DbCartItemTable
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.carts.UpdateCartRequestV2
import com.faire.proto.product.PriceRegion
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@ExtendWith(TestMetricsExtension::class)
@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class CartsIdentifyStaleCartItemsJobHandlerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var handler: CartsIdentifyStaleCartItemsJobHandler

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent

    @BeforeEach
    fun setup() {
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
    }

    @Test
    fun `product option trigger for an open-sizing product recomputes issues for all sibling cart items`() {
        val product = buildProductWithCartItems(perStyleMinOrderQuantity = 3L)

        eventBus.takeEvents<RecalculateCartItemIssuesEvent>()
        handler.handle(
            IdentifyStaleCartItemsJob(
                productOptionToken = product.options[0].token,
                triggerSource = CartItemIssueTriggerSource.PRICE,
            ),
        )

        val events = eventBus.takeEvents<RecalculateCartItemIssuesEvent>()
        assertThat(events.map { it.cartItemToken }).containsExactlyInAnyOrderElementsOf(
            cartItemTokensForProduct(product.token),
        )
        val scope = CartItemIssueLookupScope.WIDENED_OPEN_SIZING_PRODUCT
        val price = CartItemIssueTriggerSource.PRICE
        assertThat(events.flatMap { it.origins() }.distinct())
            .containsExactly(CartItemIssueAttribution(CartItemIssueOrigin(price, scope), 1.0))
        assertThatMetric(CartItemIssuePipelineMetric)
            .withLabels(
                CartItemIssuePipelineMetric.Labels.STAGE withValue CartItemIssuePipelineStage.SHADOW_NO_PRICE_WIDENING,
                CartItemIssuePipelineMetric.Labels.SOURCE withValue price,
                CartItemIssuePipelineMetric.Labels.SCOPE withValue scope,
                CartItemIssuePipelineMetric.Labels.BATCH_SOURCE withValue price,
            )
            .hasCountOf(2)
    }

    @Test
    fun `product option trigger for a non-open-sizing product only recomputes issues for that item`() {
        val product = buildProductWithCartItems(perStyleMinOrderQuantity = 0L)

        eventBus.takeEvents<RecalculateCartItemIssuesEvent>()
        handler.handle(IdentifyStaleCartItemsJob(productOptionToken = product.options[0].token))

        val events = eventBus.takeEvents<RecalculateCartItemIssuesEvent>()
        val triggeredCartItemToken = cartItemTokenForProductOption(product.options[0].token)
        assertThat(events.map { it.cartItemToken }).containsExactly(triggeredCartItemToken)
        assertThat(events.single().origins()).containsExactly(
            CartItemIssueAttribution(
                CartItemIssueOrigin(CartItemIssueTriggerSource.OTHER, CartItemIssueLookupScope.DIRECT_OPTION),
                1.0,
            ),
        )
    }

    @Test
    fun `price shadow lookup is opt in and does not change published candidates`() {
        val product = buildProductWithCartItems(perStyleMinOrderQuantity = 0L)
        val job = IdentifyStaleCartItemsJob(
            productOptionToken = product.options[0].token,
            triggerSource = CartItemIssueTriggerSource.PRICE,
            priceChange = CartItemIssuePriceChange(PriceRegion.CAN, null, CartItemIssuePriceRow(1000L, 2000L, "CAD")),
        )
        val price = CartItemIssueTriggerSource.PRICE
        val shadowTransaction = assertThatMetric(CartItemIssueDbCostMetric).withLabels(
            CartItemIssueDbCostMetric.Labels.STAGE withValue CartItemIssueDbCostStage.SHADOW_PRICE_TRANSACTION,
            CartItemIssueDbCostMetric.Labels.SOURCE withValue price,
            CartItemIssueDbCostMetric.Labels.SCOPE withValue CartItemIssueLookupScope.DIRECT_OPTION,
            CartItemIssueDbCostMetric.Labels.BATCH_SOURCE withValue price,
        )
        eventBus.takeEvents<RecalculateCartItemIssuesEvent>()

        handler.handle(job)

        val baselineEvent = eventBus.takeEvents<RecalculateCartItemIssuesEvent>().single()
        shadowTransaction.recordedNoMetrics()

        settingsMutator.writeSingleValue(ENABLE_CART_ITEM_ISSUE_PRICE_SHADOW_LOOKUP, true)
        handler.handle(job)

        assertThat(eventBus.takeEvents<RecalculateCartItemIssuesEvent>().single())
            .usingRecursiveComparison()
            .ignoringFields("originalCreationTime")
            .isEqualTo(baselineEvent)
        shadowTransaction.recordedAtLeastOneMetric()
    }

    @Test
    fun `identify counts a job even when it emits no events`() {
        val product = productBuilderProvider.get().build(brand)
        eventBus.takeEvents<RecalculateCartItemIssuesEvent>()

        handler.handle(
            IdentifyStaleCartItemsJob(
                productToken = product.token,
                triggerSource = CartItemIssueTriggerSource.OTHER,
            ),
        )

        assertThat(eventBus.takeEvents<RecalculateCartItemIssuesEvent>()).isEmpty()
        assertThatMetric(CartItemIssuePipelineMetric)
            .withLabels(
                CartItemIssuePipelineMetric.Labels.STAGE withValue CartItemIssuePipelineStage.IDENTIFY_JOB,
                CartItemIssuePipelineMetric.Labels.SOURCE withValue CartItemIssueTriggerSource.OTHER,
                CartItemIssuePipelineMetric.Labels.SCOPE withValue CartItemIssueLookupScope.OTHER_DIRECT_ENTITY,
                CartItemIssuePipelineMetric.Labels.BATCH_SOURCE withValue CartItemIssueTriggerSource.OTHER,
            )
            .hasCountOf(1)
    }

    private fun buildProductWithCartItems(perStyleMinOrderQuantity: Long): TestSetupProduct {
        val product = productBuilderProvider.get()
            .setPerStyleMinOrderQuantity(perStyleMinOrderQuantity)
            .addProductOptionVariant("size", "7")
            .addProductOptionVariant("size", "8")
            .addProductOptionVariant("size", "9")
            .build(brand)

        retailerUser.updateCart(
            product.options.map { option ->
                UpdateCartRequestV2.CartItemForUpdate(productOptionToken = option.token.id, quantity = 1L)
            },
        )

        return product
    }

    private fun cartItemTokenForProductOption(productOptionToken: Token<PRODUCT_OPTION>): Token<CART_ITEM> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.productOptionToken, productOptionToken)
                addEq(cartItems.cartToken, retailerUser.cartToken)
                project(cartItems.token)
            }.uniqueResult()!!
        }
    }

    private fun cartItemTokensForProduct(productToken: Token<PRODUCT>): Set<Token<CART_ITEM>> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnProjectedCriteria(DbCartItemTable) { cartItems ->
                addEq(cartItems.productToken, productToken)
                addEq(cartItems.cartToken, retailerUser.cartToken)
                project(cartItems.token)
            }.set()
        }
    }
}
