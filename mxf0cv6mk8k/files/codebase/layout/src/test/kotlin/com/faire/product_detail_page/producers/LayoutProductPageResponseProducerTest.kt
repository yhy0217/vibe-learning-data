package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.TokenType.RETAILER_BOARD
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.session.FakeRetailerSessionData
import com.faire.images.to1x1Image
import com.faire.images.to3x4Image
import com.faire.layout.retailers.ProductBoardMembership
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.pdp.information_sections.ProductInformationSectionsKinesisRecorder
import com.faire.pdp.producers.suggested_orders.SuggestedOrdersSectionOutput
import com.faire.pdp.producers.suggested_orders.VariantUpsellEligibleRecorder
import com.faire.product_detail_page.producers.ProductPageSettingsToAssignOnViewProducer.SettingsToAssignOnPageView
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.toApplicableForTest
import com.faire.proto.data.Brand
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Image
import com.faire.proto.data.PdpShippingInformation
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.proto.samples.BrandSampleProgram
import com.faire.settings.types.ShippingTimeEstimate
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.Test

private const val IMAGE_TOKEN = "i_1"
private const val IMAGE_URL = "image.jpg"
private const val BRAND_TOKEN = "b_123"
private const val PRODUCT_NAME = "Test Product"
private const val BRAND_NAME = "Test Brand"
private const val SHIPPING_HEADER = "Shipping"
private const val SUGGESTED_TITLE = "Suggested title"
private const val OPTION_TOKEN = "po_1"
private const val OPTION_IMAGE_URL = "https://cdn.faire.com/fastly/option.jpeg"
private const val CLOUDINARY_CROP_FILL_TAG = "cloudinary_crop_fill"
private const val REQUEST_ID = "request_id"

private val squareOptionImage = Image(
    token = "i_option",
    url = OPTION_IMAGE_URL,
    tags = listOf(CLOUDINARY_CROP_FILL_TAG),
).to1x1Image()
private val optionWithSquareImage = ProductOption(token = OPTION_TOKEN, images = listOf(squareOptionImage))

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutProductPageResponseProducerTest {
    private val receivedRequestIds = mutableListOf<String>()
    private val receivedServesVerticalImagery = mutableListOf<Boolean>()
    private val pdpProductExperimentationDecorator = mockk<PdpProductExperimentationDecorator> {
        every { decorate(any(), any(), any(), any(), any(), any()) } answers {
            receivedRequestIds.add(arg(4))
            receivedServesVerticalImagery.add(arg(5))
            firstArg()
        }
    }
    private val variantUpsellEligibleRecorder = mockk<VariantUpsellEligibleRecorder>(relaxed = true)
    private val producer = LayoutProductPageResponseProducer(
        pdpProductExperimentationDecorator = pdpProductExperimentationDecorator,
        productInformationSectionsKinesisRecorder = mockk<ProductInformationSectionsKinesisRecorder>(relaxed = true),
        stringTranslator = mockk<StringTranslator>(relaxed = true),
        variantUpsellEligibleRecorder = variantUpsellEligibleRecorder,
    )

    @Test
    fun `passes the product page request id to the response and the decorator`() {
        val result = callProducer()

        assertThat(result.requestId).isEqualTo(REQUEST_ID)
        assertThat(receivedRequestIds.single()).isEqualTo(REQUEST_ID)
    }

    @Test
    fun `copies board tokens and isSaved from product board membership`() {
        val boardToken = "rb_board".toToken<RETAILER_BOARD>()
        val result = callProducer(
            productBoardMembership = ProductBoardMembership(
                boardTokens = listOf(boardToken),
                isSaved = true,
            ),
        )

        with(result.product!!) {
            assertThat(boardTokens).containsExactly(boardToken.id)
            assertThat(isSaved).isTrue()
        }
    }

    @Test
    fun `sets the brand minimum order amount and apparel flag from their producers`() {
        val brandMinimumOrderAmount = moneyOf(250_00, USD)

        val result = callProducer(brandMinimumOrderAmount = brandMinimumOrderAmount, isApparelBrand = true)

        with(result.brand!!) {
            assertThat(minimumOrderAmount).isEqualTo(brandMinimumOrderAmount)
            assertThat(isApparel).isTrue()
        }
    }

    @Test
    fun `sets isHighlightedProductForPromotionalEvent to true from its producer`() {
        val result = callProducer(isHighlightedProductForPromotionalEvent = true)

        assertThat(result.product!!.isHighlightedProductForPromotionalEvent).isTrue()
    }

    @Test
    fun `sets isHighlightedProductForPromotionalEvent to an explicit false from its producer`() {
        val result = callProducer(isHighlightedProductForPromotionalEvent = false)

        assertThat(result.product!!.isHighlightedProductForPromotionalEvent).isFalse()
    }

    @Test
    fun `converts option images to 3x4 when the gallery is vertical`() {
        val result = callProducer(
            productOptions = mapOf(OPTION_TOKEN.toToken<PRODUCT_OPTION>() to optionWithSquareImage),
            showVerticalImage = true,
        )

        val optionImage = result.product!!.options.getValue(OPTION_TOKEN).images.single()
        assertThat(optionImage.optimizedUrl).isEqualTo(squareOptionImage.to3x4Image().optimizedUrl)
        assertThat(optionImage.optimizedUrl).isNotEqualTo(squareOptionImage.optimizedUrl)
    }

    @Test
    fun `leaves option images unchanged when the gallery is not vertical`() {
        val result = callProducer(
            productOptions = mapOf(OPTION_TOKEN.toToken<PRODUCT_OPTION>() to optionWithSquareImage),
            showVerticalImage = false,
        )

        assertThat(result.product!!.options.getValue(OPTION_TOKEN)).isEqualTo(optionWithSquareImage)
    }

    @Test
    fun `leaves option images unchanged when the client does not render vertical imagery`() {
        val result = callProducer(
            productOptions = mapOf(OPTION_TOKEN.toToken<PRODUCT_OPTION>() to optionWithSquareImage),
            showVerticalImage = true,
            clientRendersVerticalImagery = false,
        )

        assertThat(result.product!!.options.getValue(OPTION_TOKEN)).isEqualTo(optionWithSquareImage)
        assertThat(result.product!!.visuals!!.showVerticalImage).isTrue()
    }

    @Test
    fun `tells the decorator it serves vertical imagery only when the client renders it`() {
        callProducer(showVerticalImage = true, clientRendersVerticalImagery = true)
        callProducer(showVerticalImage = true, clientRendersVerticalImagery = false)
        callProducer(showVerticalImage = false, clientRendersVerticalImagery = true)

        assertThat(receivedServesVerticalImagery).containsExactly(true, false, false)
    }

    @Test
    fun `PdpBrand hasImprovedCustomizations reflects the produced value when true`() {
        assertThat(
            callProducer(hasImprovedCustomizations = true).brand!!.hasImprovedCustomizations,
        ).isTrue()
    }

    @Test
    fun `PdpBrand hasImprovedCustomizations reflects the produced value when false`() {
        assertThat(
            callProducer(hasImprovedCustomizations = false).brand!!.hasImprovedCustomizations,
        ).isFalse()
    }

    private fun callProducer(
        productBoardMembership: ProductBoardMembership = ProductBoardMembership(),
        productOptions: Map<Token<PRODUCT_OPTION>, ProductOption> = mapOf(),
        showVerticalImage: Boolean = false,
        clientRendersVerticalImagery: Boolean = true,
        hasImprovedCustomizations: Boolean = false,
        brandMinimumOrderAmount: FaireMoney? = null,
        isApparelBrand: Boolean = false,
        isHighlightedProductForPromotionalEvent: Boolean = false,
    ): ProductPageResponse {
        val productToken = Token.generate<PRODUCT>()
        val image = Image(token = IMAGE_TOKEN, url = IMAGE_URL)
        val suggestion = ProductContentSuggestion(
            productToken = productToken,
            title = ProductContentSuggestion.TitleSuggestion(
                byModelVersion = mapOf(TitleRecommendation.ModelVersion.V3 to SUGGESTED_TITLE),
            ),
        )

        return producer.produce(
            apiException = null,
            productData = EnhancedProductProducer.EnhancedProductData(
                product = Product(token = productToken.id, brandToken = BRAND_TOKEN, images = listOf(image)),
                capitalizedProductName = UserTranslatedString(PRODUCT_NAME),
                capitalizedProductDescription = null,
                madeIn = null,
            ),
            productOptions = productOptions,
            purchaseInformation = PdpProduct.PurchaseInformation(),
            shippingSectionHeaderText = SHIPPING_HEADER,
            infoTexts = listOf(),
            disclaimers = listOf(),
            brand = Brand(token = BRAND_TOKEN, name = BRAND_NAME),
            brandMinimumOrderAmount = brandMinimumOrderAmount,
            isApparelBrand = isApparelBrand,
            shippingTimeEstimate = ShippingTimeEstimate(lowerBoundDays = 1, upperBoundDays = 3),
            estimatedGetByDateRangeFormatted = null,
            activePromoCollections = listOf(),
            publishedProductsCount = null,
            brandSizeChart = null,
            isFoodAndBeverage = false,
            isHighlightedProductForPromotionalEvent = isHighlightedProductForPromotionalEvent,
            brandSampleProgram = BrandSampleProgram(),
            visuals = PdpProduct.Visuals(images = listOf(image), showVerticalImage = showVerticalImage),
            productAttributeTags = listOf(),
            informationSectionGroups = listOf(),
            productBoardMembership = productBoardMembership,
            brandReviewSummary = null,
            volumePricingData = VolumePricingDataProducer.VolumePricingData(hasVolumePricing = false),
            fulfilledByFaireBenefitsType = null,
            settingsToAssignOnPageView = SettingsToAssignOnPageView(setOf()),
            applicableSuggestion = suggestion.toApplicableForTest(),
            sessionData = FakeRetailerSessionData(Token.generate<RETAILER>()),
            suggestedOrdersSectionOutput = SuggestedOrdersSectionOutput.NONE,
            categorySpecificInfo = null,
            pdpShippingInformation = PdpShippingInformation(),
            productLeadTimeConfig = null,
            hasImprovedCustomizations = hasImprovedCustomizations,
            localeKey = LocaleKey.ENGLISH,
            requestId = REQUEST_ID,
            clientRendersVerticalImagery = clientRendersVerticalImagery,
        )
    }
}
