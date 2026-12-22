package com.faire.layout.product_page

import com.faire.address.Country
import com.faire.address.LegacyStateOrProvince
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.users.RetailerUserTester
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.StringTranslator
import com.faire.messenger.MessengerSetting.MESSENGER_ENTRY_POINT_WINDOW_VS_MODAL_XP_260901
import com.faire.messenger.client.FakeMessengerServiceClient
import com.faire.product.CountType
import com.faire.proto.data.Avatar
import com.faire.proto.data.ButtonElement
import com.faire.proto.data.ButtonUIElement
import com.faire.proto.data.ColorTokenKey
import com.faire.proto.data.Component
import com.faire.proto.data.FaireIcon
import com.faire.proto.data.Image
import com.faire.proto.data.Spacing
import com.faire.proto.data.TextElement
import com.faire.proto.data.TextStyleType
import com.faire.proto.languages.Language
import com.faire.proto.layout.LayoutBrand
import com.faire.settings.MobilePDPSettings.PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
@MiskTest(startService = true)
internal class ProductPageMoreFromBrandHeaderElementProviderTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var messengerServiceClient: FakeMessengerServiceClient

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var provider: LayoutProductPageMoreFromBrandHeaderElementProvider

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    private lateinit var retailerUser: RetailerUserTester

    @BeforeEach
    fun setUp() {
        retailerUser = retailerUserTesterFactory.create(
            country = Country.USA,
        )
        settingsMutator.writeSingleValue(MESSENGER_ENTRY_POINT_WINDOW_VS_MODAL_XP_260901, false)
        // Reset the fake messenger service client to default behavior for each test
        messengerServiceClient.resetToEnableMessengerByDefault()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader returns null when brand has only one published product`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with only 1 published product
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 1,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader returns null when brand has no published products`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with 0 published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 0,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader returns component when brand has multiple published products`() {
        val brandName = "Test Brand"
        val brand = testSetupHelper.createBrand(
            name = brandName,
            basedInCity = "San Francisco",
            basedInState = LegacyStateOrProvince.CA,
            basedInCountry = Country.USA,
        )
        testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(ownerUserToken = null) // No owner user token
        }

        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 5,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!) {
            assertThat(loggingData?.componentName).contains("product_page_more_from_maker_header")
            assertThat(loggingData?.requestId).isEqualTo("test-request-id")
            assertThat(isRequiredForInteractivity).isFalse()

            val headerComponent = headerComponent!!
            assertThat(headerComponent.title?.text).contains(brandName)
            assertThat(headerComponent.title?.style?.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
            assertThat(headerComponent.title?.style?.type).isEqualTo(TextStyleType.PARAGRAPH)

            // Check subtitle contains location info
            assertThat(headerComponent.subTitle?.text).contains("San Francisco")
            assertThat(headerComponent.subTitle?.style?.color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)

            // The whole header row should navigate to the brand page when tapped.
            assertThat(headerComponent.onClick).hasSize(1)
            assertThat(headerComponent.onClick.first().navigate).isNotNull()

            // Check avatar
            assertThat(headerComponent.avatarElement?.avatar?.style?.size).isEqualTo(Avatar.AvatarSize.S)
            assertThat(headerComponent.avatarElement?.onClick).hasSize(2) // navigate + logging

            // Check buttons - should have "Shop products" button
            assertThat(headerComponent.buttonList).hasSize(1) // no message button since no ownerUserToken
            val shopButton = headerComponent.buttonList.first()
            assertThat(shopButton.variant).isEqualTo(ButtonElement.ButtonVariant.PRIMARY)
            assertThat(shopButton.text).contains("5") // published product count
            assertThat(shopButton.onClick).hasSize(2) // navigate + logging

            // Check logging actions
            assertThat(onView).hasSize(1)
            assertThat(onView.first().logEvent?.eventName).isEqualTo("product_info-more_from_brand-view")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader includes message brand button for verified retailer with brand owner`() {
        val brand = testSetupHelper.createBrand(
            name = "Test Brand",
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create verified retailer
        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(identityConfirmed = true)
        }

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = true,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Should have both "Shop products" and "Message brand" buttons
            assertThat(buttonList).hasSize(2)

            val shopButton = buttonList.first { it.variant == ButtonElement.ButtonVariant.PRIMARY }
            assertThat(shopButton.text).contains("3")

            val messageButton = buttonList.first { it.variant == ButtonElement.ButtonVariant.SECONDARY }
            assertThat(messageButton.iconAndText?.text).contains("Message")
            assertThat(messageButton.iconAndText?.icon?.type).isEqualTo(FaireIcon.Type.CHAT_BUBBLE)
            assertThat(messageButton.onClick).hasSize(2) // navigate + logging
            assertThat(messageButton.onClick.first().navigate).isNotNull()
            assertThat(messageButton.onClick.first().openMessenger).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader excludes message brand button for unverified retailer when blocked`() {
        val brand = testSetupHelper.createBrand(
            name = "Test Brand",
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create unverified retailer
        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(identityConfirmed = false)
        }

        // Configure fake messenger service to block messaging for unverified retailer
        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Should only have "Shop products" button, no message button
            assertThat(buttonList).hasSize(1)

            val shopButton = buttonList.first()
            assertThat(shopButton.variant).isEqualTo(ButtonElement.ButtonVariant.PRIMARY)
            assertThat(shopButton.text).contains("3")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader excludes message brand button when brand has no owner`() {
        val brand = testSetupHelper.createBrand(
            name = "Test Brand",
        )
        testSetupHelper.updateBrand(brand.token) { event ->
            event.copy(ownerUserToken = null) // Remove owner user token
        }
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create verified retailer
        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(identityConfirmed = true)
        }

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 4,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Should only have "Shop products" button, no message button
            assertThat(buttonList).hasSize(1)

            val shopButton = buttonList.first()
            assertThat(shopButton.variant).isEqualTo(ButtonElement.ButtonVariant.PRIMARY)
            assertThat(shopButton.text).contains("4")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader adds top shop styling for top shop brands`() {
        val brand = testSetupHelper.createBrand(
            name = "Top Shop Brand",
            isCurrentlyTopShop = true,
            basedInCity = "Los Angeles",
            basedInState = LegacyStateOrProvince.CA,
            basedInCountry = Country.USA,
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 10,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Check top shop avatar border styling
            assertThat(avatarElement?.avatar?.style?.border?.borderColor)
                .isEqualTo(ColorTokenKey.TOP_SHOP_ICON_GREEN)
            assertThat(avatarElement?.avatar?.style?.border?.borderStyle)
                .isEqualTo(Avatar.AvatarStyle.AvatarBorderStyle.SLATE_OUTLINED)

            // Check subtitle has bullet point prefix for top shop
            assertThat(subTitle?.text).startsWith("• ")
            assertThat(subTitle?.text).contains("Los Angeles")

            // Check inline CTA button for top shop
            assertThat(inlineCtaButton).isNotNull()
            assertThat(inlineCtaButton?.variant).isEqualTo(ButtonElement.ButtonVariant.TERTIARY)
            assertThat(inlineCtaButton?.iconAndText?.icon?.type)
                .isEqualTo(FaireIcon.Type.TROPHY_ICON_SECONDARY)
            assertThat(inlineCtaButton?.onClick).hasSize(2) // open modal + logging
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader includes brand profile image in avatar`() {
        val profileImage = Image(
            token = "i_123",
            url = "https://example.com/brand-image.jpg",
            type = Image.Type.HERO,
            width = 100L,
            height = 100L,
        )

        val brand = testSetupHelper.createBrand(
            name = "Image Brand",
            profileImage = profileImage,
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Check that the avatar has the correct profile image with alt text set
            assertThat(avatarElement?.avatar?.imageAvatar?.token).isEqualTo(profileImage.token)
            assertThat(avatarElement?.avatar?.imageAvatar?.url).isEqualTo(profileImage.url)
            assertThat(avatarElement?.avatar?.imageAvatar?.altText).isEqualTo("Brand avatar")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader does not set alt text when brand has no profile image`() {
        val brand = testSetupHelper.createBrand(
            name = "No Image Brand",
            profileImage = null, // Explicitly set no profile image
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Check that when no profile image, imageAvatar is null (no alt text to set)
            assertThat(avatarElement?.avatar?.imageAvatar).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader sets translated alt text for French retailer`() {
        val profileImage = Image(
            token = "i_123",
            url = "https://example.com/brand-image.jpg",
            type = Image.Type.HERO,
            width = 100L,
            height = 100L,
        )

        val brand = testSetupHelper.createBrand(
            name = "French Test Brand",
            profileImage = profileImage,
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create French retailer
        val frenchRetailerUser = retailerUserTesterFactory.create(
            language = Language.FRA,
            country = Country.FRA,
        )

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        val result = frenchRetailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Check that the avatar has the French translation of alt text
            assertThat(avatarElement?.avatar?.imageAvatar?.token).isEqualTo(profileImage.token)
            assertThat(avatarElement?.avatar?.imageAvatar?.url).isEqualTo(profileImage.url)
            assertThat(avatarElement?.avatar?.imageAvatar?.altText).isEqualTo(
                stringTranslator.get(
                    localeKey = FRENCH,
                    key = "layout.api.product.more-from-brand.brand_avatar_alt_text",
                ),
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader calls GetMessengerEligibilityChecker and shows message button when canStartConversation is true`() {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )

        // Configure fake messenger service to allow messaging
        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = true,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Should have both "Shop products" and "Message brand" buttons
            assertThat(buttonList).hasSize(2)

            val messageButton = buttonList.first { it.variant == ButtonElement.ButtonVariant.SECONDARY }
            assertThat(messageButton.iconAndText?.text).contains("Message")
            assertThat(messageButton.iconAndText?.icon?.type).isEqualTo(FaireIcon.Type.CHAT_BUBBLE)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `getBrandMiniShopHeader calls GetMessengerEligibilityChecker and hides message button when canStartConversation is false`() {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        // Create brand product count with multiple published products
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 2,
        )

        // Configure fake messenger service to block messaging
        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )
        }

        assertThat(result).isNotNull()

        with(result!!.headerComponent!!) {
            // Should only have "Shop products" button, no message button
            assertThat(buttonList).hasSize(1)

            val shopButton = buttonList.first()
            assertThat(shopButton.variant).isEqualTo(ButtonElement.ButtonVariant.PRIMARY)
            assertThat(shopButton.text).contains("2")
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildRedesignComponent renders page heading title and swapped buttons`() {
        val brandName = "Redesign Brand"
        val brand = testSetupHelper.createBrand(name = brandName)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.updateRetailer(retailerUser.token) { event ->
            event.copy(identityConfirmed = true)
        }

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 5,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = true,
        )

        val redesign = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildRedesignComponent(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = brandName),
            )
        }

        with(redesign.headerComponent!!) {
            // Brand information (avatar + location subtitle) is replaced by a page-heading title.
            assertThat(avatarElement).isNull()
            assertThat(subTitle).isNull()
            assertThat(title!!.text).isEqualTo("More from $brandName")
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(titleElement!!.slateTextSegments.first().content).isEqualTo("More from $brandName")
            assertThat(titleElement!!.slateTextSegments.first().type).isEqualTo(TextStyleType.PAGE_HEADER)

            // The header row's tap-to-brand-page action carries over from the original header.
            assertThat(onClick).hasSize(1)
            assertThat(onClick.first().navigate).isNotNull()

            // FE does not support the new Slate button (buttonListElement) yet, so only the deprecated
            // buttonList is populated.
            assertThat(buttonListElement).isEmpty()

            // Buttons are swapped: Message (secondary) on the left, Shop all (primary) on the right.
            assertThat(buttonList).hasSize(2)
            val messageButton = buttonList.first()
            assertThat(messageButton.variant).isEqualTo(ButtonElement.ButtonVariant.SECONDARY)
            assertThat(messageButton.iconAndText?.text).contains("Message")
            // onClick events move with the buttons.
            assertThat(messageButton.onClick).hasSize(2)

            val shopButton = buttonList.last()
            assertThat(shopButton.variant).isEqualTo(ButtonElement.ButtonVariant.PRIMARY)
            assertThat(shopButton.text).contains("5")
            assertThat(shopButton.onClick).hasSize(2)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildRedesignComponent falls back to generic title when brand has no name`() {
        val brand = testSetupHelper.createBrand(name = "Some Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val redesign = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildRedesignComponent(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = null),
            )
        }

        assertThat(redesign.headerComponent!!.title!!.text).isEqualTo("More from this brand")
        assertThat(redesign.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader renders PAGE_HEADER brand name with EMPHASIS and location subtitle`() {
        val brandName = "Artisan Goods Co"
        val brand = testSetupHelper.createBrand(
            name = brandName,
            basedInCity = "Portland",
            basedInState = LegacyStateOrProvince.OR,
            basedInCountry = Country.USA,
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildMobileInfoHierarchyHeader(
                originalComponent = original,
                brand = LayoutBrand(
                    token = brand.token.id,
                    name = brandName,
                    basedInCity = "Portland",
                    basedInState = "OR",
                    basedInCountry = "US",
                ),
            )
        }

        with(result.headerComponent!!) {
            assertThat(title!!.text).isEqualTo(brandName)
            assertThat(title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
            assertThat(title!!.style!!.decorator).isEqualTo(TextElement.TextDecorator.EMPHASIS)
            assertThat(subTitle!!.text).contains("Portland")
            assertThat(subTitle!!.style!!.type).isEqualTo(TextStyleType.PARAGRAPH)

            // The header row's tap-to-brand-page action carries over from the original header.
            assertThat(onClick).hasSize(1)
            assertThat(onClick.first().navigate).isNotNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader shows trailing icon button when messaging is enabled`() {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = true,
        )

        val result = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildMobileInfoHierarchyHeader(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = "Test Brand"),
            )
        }

        with(result.headerComponent!!) {
            assertThat(trailingIconButtonElement).isNotNull()
            val icon = trailingIconButtonElement!!.iconButtonUIElement!!.icon!!
            assertThat(icon.type).isEqualTo(FaireIcon.Type.CHAT_BUBBLE)
            assertThat(icon.iconSize).isNull()
            assertThat(icon.colorToken).isNull()
            assertThat(trailingIconButtonElement!!.onClick).hasSize(2) // navigate + logging
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader omits trailing icon button when messaging is disabled`() {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildMobileInfoHierarchyHeader(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = "Test Brand"),
            )
        }

        assertThat(result.headerComponent!!.trailingIconButtonElement).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader omits trailing icon button on the app when the message entrypoint is in the top nav`() {
        settingsMutator.writeSingleValue(PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015, true)

        val result = actionScopedRequestInformationProvider.asRetailerMobileApp {
            buildMobileHeaderForMessageableBrand()
        }

        assertThat(result.headerComponent!!.trailingIconButtonElement).isNull()
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader keeps trailing icon button on the app when the message entrypoint is not in the top nav`() {
        settingsMutator.writeSingleValue(PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015, false)

        val result = actionScopedRequestInformationProvider.asRetailerMobileApp {
            buildMobileHeaderForMessageableBrand()
        }

        assertThat(result.headerComponent!!.trailingIconButtonElement!!.iconButtonUIElement!!.icon!!.type)
            .isEqualTo(FaireIcon.Type.CHAT_BUBBLE)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader keeps trailing icon button on web when the message entrypoint is in the top nav`() {
        settingsMutator.writeSingleValue(PDP_MESSAGE_ENTRYPOINT_TOP_NAV_261015, true)

        val result = actionScopedRequestInformationProvider.asWebBrowser {
            buildMobileHeaderForMessageableBrand()
        }

        assertThat(result.headerComponent!!.trailingIconButtonElement!!.iconButtonUIElement!!.icon!!.type)
            .isEqualTo(FaireIcon.Type.CHAT_BUBBLE)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader shows Top Shop suffix CTA for top shop brands`() {
        val brand = testSetupHelper.createBrand(
            name = "Top Shop Brand",
            isCurrentlyTopShop = true,
        )
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildMobileInfoHierarchyHeader(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = "Top Shop Brand", isTopShop = true),
            )
        }

        with(result.headerComponent!!) {
            assertThat(suffixCtaElement).isNotNull()
            assertThat(suffixCtaElement!!.button!!.icon!!.type).isEqualTo(FaireIcon.Type.TROPHY_ICON_SECONDARY)
            assertThat(suffixCtaElement!!.onClick).hasSize(2) // open modal + logging
            assertThat(suffixCtaElement!!.button!!.variant).isEqualTo(ButtonUIElement.ButtonVariant.PLAIN)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader falls back to generic title when brand has no name`() {
        val brand = testSetupHelper.createBrand(name = "Some Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)

        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildMobileInfoHierarchyHeader(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = null),
            )
        }

        assertThat(result.headerComponent!!.title!!.text).isEqualTo("More from this brand")
        assertThat(result.headerComponent!!.title!!.style!!.type).isEqualTo(TextStyleType.PAGE_HEADER)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildMobileInfoHierarchyHeader with an explanation replaces the location and Top Shop CTA in the given style`() {
        val brand = testSetupHelper.createBrand(name = "Top Shop Brand", isCurrentlyTopShop = true)
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )
        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildMobileInfoHierarchyHeader(
                originalComponent = original,
                brand = LayoutBrand(
                    token = brand.token.id,
                    name = "Top Shop Brand",
                    isTopShop = true,
                    basedInCity = "Toronto",
                ),
                explanation = "Popular with stores that bought this item",
                explanationStyle = ProductPageGridSubtitleStyleResolver.Style(
                    type = TextStyleType.LABEL,
                    color = ColorTokenKey.CORE_TEXT_SECONDARY,
                ),
            )
        }

        with(result.headerComponent!!) {
            assertThat(title!!.text).isEqualTo("More from Top Shop Brand")
            assertThat(subTitle!!.text).isEqualTo("Popular with stores that bought this item")
            val subtitleSegment = subTitleElement!!.slateTextSegments.single()
            assertThat(subtitleSegment.content).isEqualTo("Popular with stores that bought this item")
            assertThat(subtitleSegment.type).isEqualTo(TextStyleType.LABEL)
            assertThat(subtitleSegment.color).isEqualTo(ColorTokenKey.CORE_TEXT_SECONDARY)
            assertThat(suffixCtaElement).isNull()
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildSDUIRedesignComponent renders the explanation as the subtitle in the given style`() {
        val brand = testSetupHelper.createBrand(name = "Some Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )
        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = false,
        )

        val result = retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildSDUIRedesignComponent(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = "Some Brand"),
                explanation = "Popular with stores that bought this item",
                explanationStyle = ProductPageGridSubtitleStyleResolver.Style(type = TextStyleType.LABEL, color = null),
            )
        }

        with(result.headerComponent!!.subTitleElement!!.slateTextSegments.single()) {
            assertThat(content).isEqualTo("Popular with stores that bought this item")
            assertThat(type).isEqualTo(TextStyleType.LABEL)
            assertThat(color).isEqualTo(ColorTokenKey.CORE_TEXT_PRIMARY)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildShopAllComponent has no top spacing when a grid renders above it`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        val result = retailerUser.inSession {
            provider.buildShopAllComponent(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
                hasGrid = true,
            )
        }

        assertThat(result!!.style!!.topSpacing).isEqualTo(Spacing.SPACING_NONE)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `buildShopAllComponent adds top spacing when there is no grid above it`() {
        val brand = testSetupHelper.createBrand()
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )

        val result = retailerUser.inSession {
            provider.buildShopAllComponent(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
                hasGrid = false,
            )
        }

        assertThat(result!!.style!!.topSpacing).isEqualTo(Spacing.R)
    }

    private fun buildMobileHeaderForMessageableBrand(): Component {
        val brand = testSetupHelper.createBrand(name = "Test Brand")
        val product = testSetupHelper.createProductForBrand(brandToken = brand.token)
        testSetupHelper.createBrandProductCount(
            brandToken = brand.token,
            countType = CountType.PUBLISHED,
            identifier = null,
            categoryTreeType = null,
            categoryTreeUserGroup = null,
            totalCount = 3,
        )
        messengerServiceClient.setRetailerMessengerEligibilityResponse(
            retailerToken = retailerUser.token.id,
            brandToken = brand.token.id,
            canStartConversation = true,
        )

        return retailerUser.inSession {
            val original = provider.getBrandMiniShopHeader(
                brandToken = brand.token,
                productToken = product.token,
                requestId = "test-request-id",
            )!!
            provider.buildMobileInfoHierarchyHeader(
                originalComponent = original,
                brand = LayoutBrand(token = brand.token.id, name = "Test Brand"),
            )
        }
    }
}
