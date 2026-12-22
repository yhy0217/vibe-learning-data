package com.faire.layout.category_page.global_layout_recommenders

import com.faire.category.CategoryPathIdentifiers.INSIDER_FREE_SHIPPING
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.LayoutServiceSetting.ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720
import com.faire.layout.MembershipTestUtils
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.UnimplementedLayoutCompilerContext
import com.faire.layout.server_driven_ui_converters.LayoutElementConversionInput
import com.faire.layout.users.RetailerUserTester
import com.faire.layout_compiler.LayoutCompilerContext
import com.faire.layout_compiler.UnimplementedLayoutCalculatorContext
import com.faire.proto.data.BannerComponent
import com.faire.proto.data.BannerVariant
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.Component
import com.faire.proto.data.LayoutElement
import com.faire.proto.data.LayoutElement.DisplayPage.CATEGORY_PAGE
import com.faire.proto.data.LayoutElement.PageVariant.ALL
import com.faire.proto.data.LayoutElement.Placement.ABOVE_TITLE
import com.faire.proto.data.LayoutElement.Type.INSIDER_SHOPPING_PAGE_UPSELL_BANNER
import com.faire.proto.data.Membership
import com.faire.proto.data.SplitImageBannerComponent.ImageSize
import com.faire.proto.data.SplitImageBannerComponent.MinHeight
import com.faire.proto.layout.LayoutRetailer
import com.faire.proto.slate.foundations.Color
import com.faire.retailers.insider.InsiderCoreSetting.INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126
import com.faire.retailers.insider.MembershipEligibility
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val BACKGROUND_COLOR = "#154548"
private const val WHITE_COLOR = "#FFFFFF"
private const val OTHER_CATEGORY_IDENTIFIER = "other_category"
private const val INSIDER_CATEGORY_ENROLLMENT_LINK = "/category/Insider?insiderEnrolment=1"
private const val SPLIT_IMAGE_BANNER_IMAGE_URL =
    "https://cdn.faire.com/fastly/44510c77a2b223d68bbfe09d413b6605f6f1eb54f368bdf991e3e3a4b2dde97b.png"

@MiskTest(startService = true)
@TagProductArea(ProductArea.INSIDER)
internal class InsiderShoppingPageUpsellBannerRecommenderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var recommender: InsiderShoppingPageUpsellBannerRecommender

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var membershipTestUtils: MembershipTestUtils

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create()
    }

    @Test
    fun `recommend returns layout element with correct properties`() {
        retailerUser.inSession {
            val elements = recommender.recommend(UnimplementedLayoutCalculatorContext())

            assertThat(elements).hasSize(1)
            with(elements.single()) {
                assertThat(type).isEqualTo(INSIDER_SHOPPING_PAGE_UPSELL_BANNER)
                assertThat(displayPage).isEqualTo(CATEGORY_PAGE)
                assertThat(placement).isEqualTo(ABOVE_TITLE)
                assertThat(categoryPageIdentifier).isEqualTo(INSIDER_FREE_SHIPPING)
                assertThat(backgroundColor).isEqualTo(BACKGROUND_COLOR)
                assertThat(mainTextColor).isEqualTo(WHITE_COLOR)
                assertThat(descriptionTextColor).isEqualTo(WHITE_COLOR)
                assertThat(mainText).isNotBlank()
                assertThat(descriptionText).isNotBlank()
            }
        }
    }

    @Test
    fun `updateOrRemoveElement returns null when secondary identifier is not insider free shipping`() {
        retailerUser.inSession {
            val context = createContext(secondaryIdentifier = OTHER_CATEGORY_IDENTIFIER)
            val element = createTestLayoutElement()

            val result = recommender.updateOrRemoveElement(context, element)

            assertThat(result).isNull()
        }
    }

    @Test
    fun `updateOrRemoveElement returns null when feature flag is disabled`() {
        settingsMutator.writeSingleValue(INSIDER_SHOPPING_PAGE_UPSELL_BANNER_ENABLED_260126, false)

        retailerUser.inSession {
            val context = createContext()
            val element = createTestLayoutElement()

            val result = recommender.updateOrRemoveElement(context, element)

            assertThat(result).isNull()
        }
    }

    @Test
    fun `updateOrRemoveElement returns element when on insider category page with feature flag enabled`() {
        retailerUser.inSession {
            val context = createContext()
            val element = createTestLayoutElement()

            val result = recommender.updateOrRemoveElement(context, element)

            with(result!!) {
                assertThat(pageVariant).isEqualTo(ALL)
                assertThat(descriptionText).isNotBlank()
            }
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `updateOrRemoveElement returns null buttonCtaText for ACTIVE membership state`() {
        membershipTestUtils.enrollInInsider(
            retailerToken = retailerUser.token,
            bucketCode = MembershipEligibility.NAM_V4_LOW,
        )

        retailerUser.inSession {
            val context = createContext(latestMembershipState = Membership.State.ACTIVE)
            val element = createTestLayoutElement()

            val result = recommender.updateOrRemoveElement(context, element)

            with(result!!) {
                assertThat(pageVariant).isEqualTo(ALL)
                assertThat(buttonCtaText).isNull()
                assertThat(ctaLink).isNull()
                assertThat(ctaTextColor).isNull()
                assertThat(ctaTextBackgroundColor).isNull()
            }
        }
    }

    @Test
    fun `getConvertedSDUIComponentClasses returns BannerComponent`() {
        retailerUser.inSession {
            val element = createTestLayoutElement()

            val componentClasses = recommender.getConvertedSDUIComponentClasses(element)

            with(componentClasses) {
                assertThat(this).hasSize(1)
                assertThat(single()).isEqualTo(BannerComponent::class)
            }
        }
    }

    @Test
    fun `finalizeSDUIComponents uses legacy TEXT_IMAGE_BANNER on mobile when split image banner setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720, false)

        retailerUser.inSession {
            val conversionInput = LayoutElementConversionInput(layoutElement = createTestLayoutElement())
            val baseComponent = Component(bannerComponent = BannerComponent())

            val finalizedComponents = recommender.finalizeSDUIComponents(
                conversionInput,
                listOf(baseComponent),
            )

            assertThat(finalizedComponents).hasSize(2)
            assertThat(finalizedComponents[0].splitImageBannerComponent).isNull()
            assertThat(finalizedComponents[0].bannerComponent?.style?.variant)
                .isEqualTo(BannerVariant.TEXT_IMAGE_BANNER)
            assertThat(finalizedComponents[1].bannerComponent?.style?.variant)
                .isEqualTo(BannerVariant.DECORATIVE_TEXT_BANNER)
        }
    }

    @Test
    fun `finalizeSDUIComponents uses a single split image banner across all web viewports when setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720, true)

        retailerUser.inSession {
            val conversionInput = LayoutElementConversionInput(layoutElement = createTestLayoutElement())
            val baseComponent = Component(bannerComponent = BannerComponent())

            val finalizedComponents = recommender.finalizeSDUIComponents(
                conversionInput,
                listOf(baseComponent),
            )

            assertThat(finalizedComponents).hasSize(1)
            with(finalizedComponents.single()) {
                assertThat(viewports).isEmpty()
                assertThat(bannerComponent).isNull()
                assertThat(splitImageBannerComponent).isNotNull()
                assertThat(splitImageBannerComponent!!.title).isEqualTo("Get free shipping with Insider")
                assertThat(splitImageBannerComponent!!.cta?.label).isEqualTo("Try Insider, free for 30 days")
                assertThat(splitImageBannerComponent!!.cta?.onClick?.single()?.navigate?.link)
                    .isEqualTo(INSIDER_CATEGORY_ENROLLMENT_LINK)
                assertThat(splitImageBannerComponent!!.backgroundColor?.slateColor)
                    .isEqualTo(Color.PROGRAM_SURFACE_INSIDER_PRIMARY_INVERSE)
                assertThat(splitImageBannerComponent!!.mobileImageUrl).isEqualTo(SPLIT_IMAGE_BANNER_IMAGE_URL)
                assertThat(splitImageBannerComponent!!.tabletImageUrl).isEqualTo(SPLIT_IMAGE_BANNER_IMAGE_URL)
                assertThat(splitImageBannerComponent!!.imageSize).isEqualTo(ImageSize.TWO_FIFTHS)
                assertThat(splitImageBannerComponent!!.minHeight).isEqualTo(MinHeight.MEDIUM)
            }
        }
    }

    @Test
    fun `finalizeSDUIComponents uses split image banner for native app when setting is on`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720, true)

        actionScopedRequestInformationProvider.asRetailerMobileApp {
            retailerUser.inSession {
                val conversionInput = LayoutElementConversionInput(layoutElement = createTestLayoutElement())
                val baseComponent = Component(bannerComponent = BannerComponent())

                val finalizedComponents = recommender.finalizeSDUIComponents(
                    conversionInput,
                    listOf(baseComponent),
                )

                assertThat(finalizedComponents).hasSize(1)
                with(finalizedComponents.single()) {
                    assertThat(bannerComponent).isNull()
                    assertThat(splitImageBannerComponent).isNotNull()
                    assertThat(splitImageBannerComponent!!.title).isEqualTo("Get free shipping with Insider")
                    assertThat(splitImageBannerComponent!!.cta?.label).isEqualTo("Try Insider, free for 30 days")
                    assertThat(splitImageBannerComponent!!.cta?.onClick?.single()?.navigate?.link).isNotBlank()
                    assertThat(splitImageBannerComponent!!.backgroundColor?.slateColor)
                        .isEqualTo(Color.PROGRAM_SURFACE_INSIDER_PRIMARY_INVERSE)
                    assertThat(splitImageBannerComponent!!.mobileImageUrl).isEqualTo(SPLIT_IMAGE_BANNER_IMAGE_URL)
                    assertThat(splitImageBannerComponent!!.tabletImageUrl).isEqualTo(SPLIT_IMAGE_BANNER_IMAGE_URL)
                    assertThat(splitImageBannerComponent!!.imageSize).isEqualTo(ImageSize.TWO_FIFTHS)
                    assertThat(splitImageBannerComponent!!.minHeight).isEqualTo(MinHeight.MEDIUM)
                }
            }
        }
    }

    @Test
    fun `finalizeSDUIComponents uses ANNOUNCEMENT_BANNER for native app when setting is off`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720, false)

        actionScopedRequestInformationProvider.asRetailerMobileApp {
            retailerUser.inSession {
                val conversionInput = LayoutElementConversionInput(layoutElement = createTestLayoutElement())
                val baseComponent = Component(bannerComponent = BannerComponent())

                val finalizedComponents = recommender.finalizeSDUIComponents(
                    conversionInput,
                    listOf(baseComponent),
                )

                assertThat(finalizedComponents).hasSize(1)
                with(finalizedComponents.single()) {
                    assertThat(splitImageBannerComponent).isNull()
                    assertThat(bannerComponent?.style?.variant).isEqualTo(BannerVariant.ANNOUNCEMENT_BANNER)
                }
            }
        }
    }

    @Test
    fun `finalizeSDUIComponents sets correct CTA link for web when button is present`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720, false)

        retailerUser.inSession {
            val conversionInput = LayoutElementConversionInput(layoutElement = createTestLayoutElement())
            val baseComponent = Component(bannerComponent = BannerComponent())

            val finalizedComponents = recommender.finalizeSDUIComponents(
                conversionInput,
                listOf(baseComponent),
            )

            val mobileComponent = finalizedComponents[0]
            val mobileCTALink = mobileComponent.bannerComponent?.bannerButton?.onClick?.single()?.navigate?.link
            assertThat(mobileCTALink).isEqualTo(INSIDER_CATEGORY_ENROLLMENT_LINK)

            val desktopComponent = finalizedComponents[1]
            val desktopCtaLink = desktopComponent.bannerComponent?.bannerButton?.onClick?.single()?.navigate?.link
            assertThat(desktopCtaLink).isEqualTo(INSIDER_CATEGORY_ENROLLMENT_LINK)
        }
    }

    @Test
    fun `finalizeSDUIComponents sets correct button variant when button is present`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720, false)

        retailerUser.inSession {
            val conversionInput = LayoutElementConversionInput(layoutElement = createTestLayoutElement())
            val baseComponent = Component(bannerComponent = BannerComponent())

            val finalizedComponents = recommender.finalizeSDUIComponents(
                conversionInput,
                listOf(baseComponent),
            )

            val mobileComponent = finalizedComponents[0]
            assertThat(mobileComponent.bannerComponent?.bannerButton?.button?.variant)
                .isEqualTo(ButtonUIElement.ButtonVariant.SECONDARY)

            val desktopComponent = finalizedComponents[1]
            assertThat(desktopComponent.bannerComponent?.bannerButton?.button?.variant)
                .isEqualTo(ButtonUIElement.ButtonVariant.SECONDARY)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `finalizeSDUIComponents returns component without button for ACTIVE membership`() {
        settingsMutator.writeSingleValue(ENABLE_SPLIT_IMAGE_BANNER_SDUI_INSIDER_260720, false)
        membershipTestUtils.enrollInInsider(
            retailerToken = retailerUser.token,
            bucketCode = MembershipEligibility.NAM_V4_LOW,
        )

        retailerUser.inSession {
            val context = createContext(latestMembershipState = Membership.State.ACTIVE)
            val updatedElement = recommender.updateOrRemoveElement(context, createTestLayoutElement())!!
            val conversionInput = LayoutElementConversionInput(layoutElement = updatedElement)
            val baseComponent = Component(bannerComponent = BannerComponent())

            val finalizedComponents = recommender.finalizeSDUIComponents(
                conversionInput,
                listOf(baseComponent),
            )

            assertThat(finalizedComponents).hasSize(2)
            for (component in finalizedComponents) {
                assertThat(component.bannerComponent?.bannerButton).isNull()
            }
        }
    }

    private fun createContext(
        secondaryIdentifier: String? = INSIDER_FREE_SHIPPING,
        latestMembershipState: Membership.State? = null,
    ): LayoutCompilerContext {
        return TestLayoutCompilerContext(
            retailerTokenOptional = retailerUser.token,
            latestMembershipState = latestMembershipState,
        ).setSecondaryIdentifier(secondaryIdentifier)
    }

    private fun createTestLayoutElement(): LayoutElement = LayoutElement(
        type = INSIDER_SHOPPING_PAGE_UPSELL_BANNER,
        displayPage = CATEGORY_PAGE,
        placement = ABOVE_TITLE,
        categoryPageIdentifier = INSIDER_FREE_SHIPPING,
        mainText = "Get free shipping with Insider",
        descriptionText = "For a limited time, get free shipping with no shipping minimums on your first Insider order.",
        buttonCtaText = "Try Insider, free for 30 days",
        ctaLink = "/user/insider/info/enrol",
    )

    private class TestLayoutCompilerContext(
        override val retailerTokenOptional: Token<RETAILER>,
        private val latestMembershipState: Membership.State?,
    ) : UnimplementedLayoutCompilerContext() {
        override val sessionData = FakeRetailerSessionData(retailerTokenOptional)

        override val retailer: LayoutRetailer = LayoutRetailer(
            token = retailerTokenOptional.id,
            latestMembershipState = latestMembershipState,
        )
    }
}
