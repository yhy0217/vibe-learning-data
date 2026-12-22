package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.app.AppHeaders
import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.OnClickEventNames.PDP_EVERGREEN_PREORDERS_CAROUSEL
import com.faire.layout.OnClickEventNames.PDP_EVERGREEN_PREORDERS_GRID
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.categories.CategoriesTestScenario
import com.faire.layout.getComponentByName
import com.faire.layout.getComponents
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product_tiles.ProductTileSetting.ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929
import com.faire.proto.data.ButtonComponent
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.CarouselComponent
import com.faire.proto.data.GridComponent
import com.faire.proto.data.GridStyle
import com.faire.proto.data.ResponsiveInt
import com.faire.proto.data.Spacing
import com.faire.proto.data.Tile.ProductTileVariant.EVALUATE_TILE
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import kotlin.reflect.jvm.jvmName

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPagePreorderRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var categoriesTestScenarioFactory: CategoriesTestScenario.Factory

    @Inject
    private lateinit var preorderFixture: ProductPagePreorderFixture

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var atsProduct: ProductEvent
    private lateinit var brand: BrandEvent
    private lateinit var preorderProducts: List<ProductEvent>
    private lateinit var preorderToken: String

    @BeforeEach
    fun setUp() {
        testScenarioRunner.setup(categoriesTestScenarioFactory)
        // These cases assert the tile and chrome contract the modernized recommenders preserve. The
        // renderable-tile XP deliberately changes the tile proto and defaults on in tests, so pin it to
        // control here; its treatment is covered by ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929's tests.
        settingsMutator.writeSingleValue(ENABLE_RENDERABLE_PRODUCT_TILE_ON_EVALUATE_260929, false)
        retailerUser = retailerUserTesterFactory.create(
            country = Country.USA,
            identityConfirmed = true,
        )

        val seeded = preorderFixture.seed()
        brand = seeded.brand
        atsProduct = seeded.atsProduct
        preorderProducts = seeded.preorderProducts
        preorderToken = preorderProducts.first().token.id

        taskRunner.runTask<GlobalLayoutCalculatorTask>()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `ATS product page preorder carousel is disabled for web`() {
        assertThat(
            retailerUser.getProductPageSDUIComponents(productToken = atsProduct.token)
                .getComponentByName("web$PDP_EVERGREEN_PREORDERS_CAROUSEL"),
        ).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can get preorder carousel in SDUI`() {
        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val component = retailerUser.getProductPageSDUIComponents(
                productToken = atsProduct.token,
            ).getComponentByName("ios$PDP_EVERGREEN_PREORDERS_CAROUSEL")
            with(component!!) {
                assertThat(loggingData!!.componentType).isEqualTo(CarouselComponent::class.jvmName)
                assertThat(isRequiredForInteractivity).isTrue()
                assertThat(layoutElement).isNull()
            }

            with(component.carouselComponent!!) {
                assertThat(header_!!.title).isEqualTo("Spring/Summer ’22")
                assertThat(header_!!.description)
                    .isEqualTo("The newest season from Slow Blink Pets is now available to preorder.")
                // The carousel renders all preorder products (16).
                // The production cap is NUM_PREORDER_PRODUCTS_ATS_CAROUSEL = 25 in
                // ProductPageAtsPreorderSduiProducerRecommender; with 16 test products we render all 16.
                assertThat(tiles).hasSize(16)
                assertThat(tiles.mapToSet { it.productTile!!.variant }).isEqualTo(setOf(EVALUATE_TILE))
                assertThat(
                    tiles.map { it.productTile!!.product!!.product!!.token },
                ).isEqualTo(preorderProducts.reversed().map { it.token.id })
                assertThat(action!!.label).isEqualTo("Shop all")
                assertThat(action!!.onClick.single().navigate!!.link).isEqualTo(
                    "https://www.faire.com/brand/${atsProduct.brandToken.id}?filters=category%3Apreorder%3Aspring_2022%2Csorting%3Anewest",
                )
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `can get preorder grid in SDUI`() {
        val ctaLink = "/brand/${brand.token.id}?filters=category%3Apreorder%3Aspring_2022%2Csorting%3Anewest"
        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val components = retailerUser.getProductPageSDUIComponents(
                productToken = preorderToken.toToken(),
            ).getComponents()

            with(components.single { it.loggingData!!.componentName == "ios$PDP_EVERGREEN_PREORDERS_GRID" }) {
                assertThat(loggingData!!.componentType).isEqualTo(GridComponent::class.jvmName)
                assertThat(layoutElement).isNull()
                assertThat(gridComponent!!.title!!.text).isEqualTo("Spring/Summer ’22")
                // The SDUI product page requests the mobile grid size, so the grid fills 8 of the season.
                assertThat(gridComponent!!.tiles).hasSize(8)
                assertThat(gridComponent!!.tiles.mapToSet { it.productTile!!.variant }).isEqualTo(
                    setOf(EVALUATE_TILE),
                )
                assertThat(gridComponent!!.columnLayout?.fixed?.numColumns).isNull()
                assertThat(gridComponent!!.columnLayout?.fixed?.responsiveNumColumns).isEqualTo(
                    ResponsiveInt(mobileAndAbove = 2, tabletAndAbove = 4, desktopAndAbove = 5),
                )
                assertThat(gridComponent!!.style)
                    .isEqualTo(
                        GridStyle(
                            rowSpacing = Spacing.R,
                            columnSpacing = Spacing.XS,
                        ),
                    )
                assertThat(style!!.horizontalSpacing).isEqualTo(Spacing.R)

                assertThat(gridComponent!!.ctaElement!!.variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
                assertThat(
                    gridComponent!!.ctaElement!!.onClick.single { it.navigate != null }.navigate!!.link,
                ).isEqualTo(ctaLink)
                assertThat(
                    gridComponent!!.ctaElement!!.onClick.single { it.logEvent != null }.logEvent!!.parameters,
                ).contains("ios$PDP_EVERGREEN_PREORDERS_GRID")
            }

            with(components.single { it.loggingData!!.componentType == ButtonComponent::class.jvmName }) {
                assertThat(layoutElement).isNull()
                val sduiButton = buttonComponent!!.button!!
                val buttonUiElement = sduiButton.button!!
                assertThat(buttonUiElement.variant).isEqualTo(ButtonUIElement.ButtonVariant.PRIMARY)
                assertThat(buttonUiElement.label).isEqualTo("Shop All")
                assertThat(buttonUiElement.contentDescription).isEqualTo("Shop All")
                assertThat(sduiButton.onClick).anyMatch { it.navigate?.link == ctaLink }
                assertThat(style!!.horizontalSpacing).isEqualTo(Spacing.R)

                val logAction = sduiButton.onClick.single { it.logEvent != null }.logEvent!!
                assertThat(logAction.eventName).isEqualTo("product_info-layout_element_cta-click")
                assertThat(logAction.parameters).contains("ios$PDP_EVERGREEN_PREORDERS_GRID")

                val legacyButton = buttonComponent!!.buttonElement!!
                assertThat(legacyButton.variant).isEqualTo(ButtonElement.ButtonVariant.PRIMARY)
                assertThat(legacyButton.text).isEqualTo("Shop All")
                assertThat(legacyButton.contentDescription).isEqualTo("Shop All")
                assertThat(legacyButton.onClick).isEqualTo(sduiButton.onClick)
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `grid and carousel reflect latest season with products`() {
        // Update products to have different ship dates (simplified version)
        repeat(16) { i ->
            testSetupHelper.updateProduct(preorderProducts[i].token) { event ->
                event.copy(
                    expectedShipDate = DateTime(2022, 4, 1, 1, 0),
                )
            }
        }

        actionScopedRequestInformationProvider.asMobileClient(appOs = AppHeaders.APP_OS_IOS) {
            val carousel = retailerUser.getProductPageSDUIComponents(productToken = atsProduct.token)
                .carouselNamed("ios$PDP_EVERGREEN_PREORDERS_CAROUSEL")!!

            assertThat(carousel.header_!!.title).isEqualTo("Spring/Summer ’22")
            assertThat(carousel.header_!!.description)
                .isEqualTo("The newest season from Slow Blink Pets is now available to preorder.")
            assertThat(carousel.productTokens()).containsExactlyElementsOf(preorderProducts.reversed().map { it.token.id })
        }
    }
}
