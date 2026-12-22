package com.faire.layout.product_page

import com.faire.brands.BrandEvent
import com.faire.catalogs.products.ProductEvent
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.CoreLayoutSetting.ENABLE_SDUI_HEADER_BRAND_DETAILS_261126
import com.faire.layout.LayoutServiceSetting.LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714
import com.faire.layout.LayoutSetting.PDP_REC_SUBTITLES_261105
import com.faire.layout.OnClickEventNames.PDP_MORE_FROM_MAKER_HEADER
import com.faire.layout.RecommenderMigrationParityTestUtils
import com.faire.layout.SduiComponentParity
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.migrating.GlobalLayoutCalculatorTask
import com.faire.layout.users.RetailerUserTester
import com.faire.product.CountType
import com.faire.proto.data.Component
import com.faire.proto.data.ViewLayout
import com.faire.settings.SettingsMutator
import com.faire.tasks.TestTaskRunner
import com.faire.test.DisableInjectorCache
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val MOBILE_COMPONENT_NAME = "android$PDP_MORE_FROM_MAKER_HEADER"
private const val WEB_COMPONENT_NAME = "web$PDP_MORE_FROM_MAKER_HEADER"

// avatarElement/avatar share a proto oneof, so the modern recommender only populates the
// deprecated avatarElement for now (by converting the new avatar (SDUIAvatar) back to
// AvatarElement), matching legacy on the wire. That round trip is lossy for fields
// avatarUIElement can't carry (e.g. Avatar.AvatarStyle's border style, and the legacy
// image-based overlay badge), so avatarElement stays an allowed diff to cover those brands.
private val AVATAR_FIELD_MIGRATION_DIFF_PATHS = setOf(
    "Component.headerComponent.avatarElement",
)

/**
 * Explicit old-vs-new end-to-end parity check for the PDP mini-shop brand header migration. It
 * renders the SDUI product page twice from the same surface — once with
 * [LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714] off (legacy
 * [ProductPageMiniShopBrandHeaderRecommender]) and once on (modern
 * [ProductPageMiniShopBrandHeaderSduiProducerRecommender]) — and asserts the two rendered
 * [com.faire.proto.data.HeaderComponent]s are equivalent (whole-`Component` ProtoDiffer comparison)
 * and keep the same page position.
 *
 * Both recommenders reuse the shared business logic on [ProductPageMoreFromBrandHeaderElementProvider],
 * though the modern recommender assembles it through the migration-path-only
 * [ProductPageMoreFromBrandHeaderElementProvider.getSDUIBrandMiniShopHeader] /
 * [ProductPageMoreFromBrandHeaderElementProvider.buildSDUIRedesignComponent]. Two scenarios are
 * exercised because the legacy/modern recommender emits either one or two components depending on
 * [com.faire.pdp.ProductPageSetting.PDP_INFO_HIERARCHY_REDESIGN_BTF_260810] and mobile-app status:
 * mobile-app clients always render a single component (the info-hierarchy header when the redesign is
 * enabled), while web clients render the two-component mobile+tablet stack (the redesign setting
 * defaults to `true` in tests).
 */
@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
@DisableInjectorCache
internal class ProductPageMiniShopBrandHeaderMigrationParityTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var taskRunner: TestTaskRunner

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Inject
    private lateinit var parityTestUtils: RecommenderMigrationParityTestUtils

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var retailerUser: RetailerUserTester
    private lateinit var brand: BrandEvent
    private lateinit var product: ProductEvent

    @BeforeEach
    fun setUp() {
        settingsMutator.writeSingleValue(PDP_REC_SUBTITLES_261105, false)
        settingsMutator.writeSingleValue(ENABLE_SDUI_HEADER_BRAND_DETAILS_261126, false)
        retailerUser = retailerUserTesterFactory.create()
        brand = testSetupHelper.createBrand()
        product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `legacy and modernized recommenders render an equivalent header on mobile`() {
        assertEquivalentStack(MOBILE_COMPONENT_NAME, ::regenerateAndFetchPageAsMobileClient)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `legacy and modernized recommenders render an equivalent mobile+tablet stack on web under PDP redesign`() {
        // PDP_INFO_HIERARCHY_REDESIGN_BTF_260810 defaults to true in tests, so the web flow exercises the
        // redesign and both arms emit a two-component (mobile-viewport + tablet-and-above) stack sharing
        // the same component name.
        assertEquivalentStack(WEB_COMPONENT_NAME, ::regenerateAndFetchPageAsWebBrowser)
    }

    private fun assertEquivalentStack(componentName: String, regenerateAndFetchPage: () -> ViewLayout) {
        val control = parityTestUtils.captureArms(
            migrationSetting = LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714,
            enabled = false,
            componentName = componentName,
            regenerateAndFetchPage = regenerateAndFetchPage,
        )
        val treatment = parityTestUtils.captureArms(
            migrationSetting = LAYOUT_PDP_MINI_SHOP_BRAND_HEADER_USE_COMPONENT_RECOMMENDER_260714,
            enabled = true,
            componentName = componentName,
            regenerateAndFetchPage = regenerateAndFetchPage,
        )

        SduiComponentParity.assertBannerFamilyStackMigration(
            control = control.components,
            treatment = treatment.components.map { it.withoutRecSubtitlesAssign() },
            extraAllowedDiffPaths = AVATAR_FIELD_MIGRATION_DIFF_PATHS,
        )
        assertSiblingsMatch(control.siblingComponentNames, treatment.siblingComponentNames)
    }

    private fun Component.withoutRecSubtitlesAssign(): Component =
        copy(onView = onView.filterNot { it.assignSetting?.settingName == PDP_REC_SUBTITLES_261105.name })

    private fun regenerateAndFetchPageAsMobileClient(): ViewLayout {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        return actionScopedRequestInformationProvider.asMobileClient {
            retailerUser.getProductPageSDUIComponents(productToken = product.token)
        }
    }

    private fun regenerateAndFetchPageAsWebBrowser(): ViewLayout {
        taskRunner.runTask<GlobalLayoutCalculatorTask>()
        return actionScopedRequestInformationProvider.asWebBrowser {
            retailerUser.getProductPageSDUIComponents(productToken = product.token)
        }
    }

    private fun assertSiblingsMatch(control: List<String>, treatment: List<String>) {
        if (control != treatment) {
            throw AssertionError(
                "Migrated component stack changed its page position when the gate flipped.\n" +
                    "  control siblings:   $control\n" +
                    "  treatment siblings: $treatment",
            )
        }
    }
}
