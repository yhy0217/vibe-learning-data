package com.faire.product

import com.faire.address.Country
import com.faire.brand.BrandAccountService
import com.faire.brand.BrandClassification
import com.faire.brand.BrandClassification.LONG_TAIL
import com.faire.brand.BrandClassification.QUALITY
import com.faire.brand.BrandOnboardingTestHelper
import com.faire.brand.editBrand
import com.faire.brand.getBrand
import com.faire.catalogs.products.ProductLifecycleStateChangeEvent.ActionUserContext
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.triggerProductLifecycleChange
import com.faire.catalogs.products.updateProduct
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.test_rule.ProductLifecycleIntegrationTestModule
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState.DRAFT
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.proto.data.ProductOption
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.websockets.WebSocketMessage.Type.BRAND_UPDATED_TO_REVIEW_STATE
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.BrandOnboardingSetting.SELF_SERVE_ENABLED_FOR_COUNTRY
import com.faire.settings.SettingsMutator
import com.faire.taxonomy.TaxonomyTypeTestUtils
import com.faire.test.RunJobs
import com.faire.test_scenario.BrandAndAdminTestScenario
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.faire.users.maker_editor.MakerEditorUserTester
import com.faire.webserver.websocket.WebsocketMessageEvent
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCTS_API)
@MiskTest(startService = true)
internal class ProductLifecycleStateTest {

    @MiskTestModule
    private val testModule = ProductLifecycleIntegrationTestModule

    @Inject
    private lateinit var makerEditorUserTesterFactory: MakerEditorUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taxonomyTypeTestUtils: TaxonomyTypeTestUtils

    @Inject
    private lateinit var testScenarioFactory: BrandAndAdminTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandOnboardingTestHelper: BrandOnboardingTestHelper

    private lateinit var brand: Brand
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        adminUser = testScenario.adminUserTester
    }

    @Test
    @RunJobs
    fun `creating 2 products updates the self-serve brand state to self-serve review`() {
        createAndOnboardBrand(classification = QUALITY, adminUser = adminUser)

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_PRODUCT_UPLOAD)

        productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_PRODUCT_UPLOAD)

        assertThat(eventBus.takeEvents<WebsocketMessageEvent>()).isEmpty()

        productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_REVIEW)

        assertWebSocketMessageWasPublishedOnStateTransition()
    }

    @Test
    @RunJobs
    fun `updating a product lifecycle state updates brand state for self-serve brands`() {
        taxonomyTypeTestUtils.createTaxonomiesForTest()
        settingsMutator.writeSingleValue(SELF_SERVE_ENABLED_FOR_COUNTRY, true)

        createAndOnboardBrand(classification = LONG_TAIL, adminUser = adminUser)

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_PRODUCT_UPLOAD)

        productBuilderProvider.get()
            .setLifecycleState(PUBLISHED)
            .build(brand)

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_PRODUCT_UPLOAD)

        val product = productBuilderProvider.get()
            .setLifecycleState(DRAFT)
            .build(brand)

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_PRODUCT_UPLOAD)

        assertThat(eventBus.takeEvents<WebsocketMessageEvent>()).isEmpty()

        serviceEventFixture.updateProduct(
            product.token!!.toToken(),
        ) { event ->
            event.copy(
                lifecycleState = PUBLISHED,
                state = Product.State.FOR_SALE,
                taxonomyTypeToken = taxonomyTypeTestUtils.fakeTaxonomyType.token!!.toToken<TAXONOMY_TYPE>(),
            )
        }

        serviceEventFixture.triggerProductLifecycleChange(
            brandToken = brand.token!!.toToken(),
            productToken = product.token!!.toToken(),
            isCustomProduct = false,
            lifecycleState = PUBLISHED,
        )

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_REVIEW)

        assertWebSocketMessageWasPublishedOnStateTransition()
    }

    @Test
    @RunJobs
    fun `creating a product updates brand state for assisted-self-serve brands`() {
        settingsMutator.writeSingleValue(SELF_SERVE_ENABLED_FOR_COUNTRY, true)

        val makerEditorUserTester = makerEditorUserTesterFactory.create()
        createAndOnboardBrand(classification = LONG_TAIL, adminUser = adminUser)

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.SELF_SERVE_PRODUCT_UPLOAD)

        brandUser.editBrand(Brand(state = Brand.State.ASSISTED_UPLOAD_PENDING))

        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.ASSISTED_UPLOAD_PENDING)

        val productToken = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            name = "Test Product",
            minOrderQuantity = Quantity(1),
            unitMultiplier = 1,
            lifecycleState = DRAFT,
        ).token

        serviceEventFixture.createProductOption(
            name = "default",
            productToken = productToken,
            brandToken = brand.token!!.toToken(),
            lifecycleState = DRAFT,
            saleState = Product.State.FOR_SALE,
            prices = listOf(
                ProductOption.Price(
                    geoConstraint = GeoConstraint(country = Country.USA.iso3166alpha3),
                    wholesalePrice = moneyOf(
                        7_50L,
                        CurrencyUnit.USD,
                    ),
                    retailPrice = moneyOf(
                        15_00L,
                        CurrencyUnit.USD,
                    ),
                ),
            ),
        )

        serviceEventFixture.triggerProductLifecycleChange(
            brandToken = brand.token!!.toToken(),
            productToken = productToken,
            isCustomProduct = false,
            lifecycleState = DRAFT,
        )
        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.ASSISTED_UPLOAD_PENDING)

        val productToken2 = serviceEventFixture.createProduct(
            brandToken = brand.token!!.toToken(),
            name = "Test product2",
            lifecycleState = DRAFT,
        ).token

        serviceEventFixture.triggerProductLifecycleChange(
            brandToken = brand.token!!.toToken(),
            productToken = productToken2,
            isCustomProduct = false,
            lifecycleState = DRAFT,
            actionUserContext = ActionUserContext(
                productCreatedSourceUserToken = makerEditorUserTester.userToken.toToken(),
                currentSessionData = ActionUserContext.SessionData(
                    userToken = makerEditorUserTester.userToken.toToken(),
                    impersonatorUserToken = null,
                    editingAsBrandToken = null,
                ),
            ),
        )
        assertThat(adminUser.getBrand(brand.token!!)!!.state).isEqualTo(Brand.State.ASSISTED_UPLOAD_STARTED)
    }

    private fun createAndOnboardBrand(classification: BrandClassification, adminUser: AdminUserTester) {
        val numberOfStockists = if (classification == QUALITY) BrandAccountService.QUALITY_BRAND_STOCKISTS else 25
        brandUser = brandOnboardingTestHelper.createSelfServeBrandAndCompleteOnboarding(
            adminUserTester = adminUser,
            addImages = false,
            numberOfStockists = numberOfStockists.toLong(),
        )
        brand = brandUser.getBrand()
    }

    private fun assertWebSocketMessageWasPublishedOnStateTransition() {
        with(eventBus.takeEvents<WebsocketMessageEvent>().single { it.message.type == BRAND_UPDATED_TO_REVIEW_STATE }) {
            assertThat(broadcast).isFalse()
            assertThat(userTokens).isEqualTo(listOf(brandUser.userToken.toToken<USER>()))
        }
    }
}
