package com.faire.product_listing_quality.suggestion

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.proto.carts.CartItemV2
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion as TitleModelVersion

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class CartProductExperimentationDecoratorTest {

    private val productToken1 = Token.generate<PRODUCT>()
    private val productToken2 = Token.generate<PRODUCT>()
    private val brandToken1: Token<BRAND> = Token.generate()
    private val brandToken2: Token<BRAND> = Token.generate()
    private val retailerToken: Token<RETAILER> = Token.generate()
    private val originalImage = Image(url = "original-image.jpg")
    private val suggestedImage = Image(url = "suggested-hero-image.jpg")

    @Nested
    @TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
    internal inner class DecorateWithExperimentTest {
        @Test
        fun `returns original items when suggestion is null`() {
            val items = listOf(createCartItemV2(productToken1))
            val suggestions = mapOf<Token<PRODUCT>, ProductContentSuggestion>()
            val experiment = createExperimentationStatus()

            val result = CartProductExperimentationDecorator.decorateWithExperiment(items, suggestions, experiment)

            assertThat(result).hasSize(1)
            assertThat(result[0].image).isEqualTo(originalImage)
        }

        @Test
        fun `returns original items when suggestion has no suggestion`() {
            val items = listOf(createCartItemV2(productToken1))
            val suggestions = mapOf(
                productToken1 to ProductContentSuggestion(productToken = productToken1),
            )
            val experiment = createExperimentationStatus()

            val result = CartProductExperimentationDecorator.decorateWithExperiment(items, suggestions, experiment)

            assertThat(result).hasSize(1)
            assertThat(result[0].image).isEqualTo(originalImage)
        }

        @Test
        fun `applies title suggestion when title experiment is enabled and suggestion has title only`() {
            val items = listOf(createCartItemV2(productToken1, name = "Original name"))
            val suggestions = mapOf(
                productToken1 to ProductContentSuggestion(
                    productToken = productToken1,
                    title = ProductContentSuggestion.TitleSuggestion(
                        byModelVersion = mapOf(TitleModelVersion.V2 to "Suggested title"),
                    ),
                    supplement = ProductContentSuggestion.Supplement(optionCount = 1),
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(),
                enabledFocusModelVersions = listOf(),
                enabledTitleModelVersions = listOf(TitleModelVersion.V2),
            )

            val result = CartProductExperimentationDecorator.decorateWithExperiment(items, suggestions, experiment)

            assertThat(result).hasSize(1)
            assertThat(result[0].name).isEqualTo("Suggested title")
            assertThat(result[0].image).isEqualTo(originalImage)
        }

        @Test
        fun `does not apply title when title model version is not enabled in experiment`() {
            val items = listOf(createCartItemV2(productToken1, name = "Original name"))
            val suggestions = mapOf(
                productToken1 to ProductContentSuggestion(
                    productToken = productToken1,
                    title = ProductContentSuggestion.TitleSuggestion(
                        byModelVersion = mapOf(TitleModelVersion.V2 to "Suggested title"),
                    ),
                    supplement = ProductContentSuggestion.Supplement(optionCount = 1),
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(),
                enabledFocusModelVersions = listOf(),
                enabledTitleModelVersions = listOf(),
            )

            val result = CartProductExperimentationDecorator.decorateWithExperiment(items, suggestions, experiment)

            assertThat(result[0].name).isEqualTo("Original name")
        }

        @Test
        fun `applies HIS suggestion when enabled in experiment`() {
            val items = listOf(createCartItemV2(productToken1))
            val heroImageSuggestion = ProductContentSuggestion.HeroImageSuggestion(
                image = suggestedImage,
                hisModelVersion = ModelVersion.V5,
                focusModelVersion = null,
            )
            val suggestions = mapOf(
                productToken1 to createSuggestion(
                    productToken = productToken1,
                    heroImage = heroImageSuggestion,
                    optionCount = 1,
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(ModelVersion.V5),
            )

            val result = CartProductExperimentationDecorator.decorateWithExperiment(items, suggestions, experiment)

            assertThat(result).hasSize(1)
            assertThat(result[0].image?.url).isEqualTo(suggestedImage.url)
        }

        @Test
        fun `does not apply HIS suggestion when not enabled in experiment`() {
            val items = listOf(createCartItemV2(productToken1))
            val heroImageSuggestion = ProductContentSuggestion.HeroImageSuggestion(
                image = suggestedImage,
                hisModelVersion = ModelVersion.V5,
                focusModelVersion = null,
            )
            val suggestions = mapOf(
                productToken1 to createSuggestion(
                    productToken = productToken1,
                    heroImage = heroImageSuggestion,
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(),
            )

            val result = CartProductExperimentationDecorator.decorateWithExperiment(items, suggestions, experiment)

            assertThat(result).hasSize(1)
            assertThat(result[0].image).isEqualTo(originalImage)
        }

        @Test
        fun `applies 3x4 XP crop to FOCUS suggestion for brands with vertical imagery`() {
            val xpTag = """xp_fastly_3x4: {"preCrop":"776,582,x0,y97,safe","canvas":"133.3p,100.0p,offset-x0.0p,offset-y0.0p","bg-color":"F1EBE6","modelVersion":"FOCUS_V2"}"""
            val focusImage1 = Image(url = "image-brand1.jpg", tags = listOf(xpTag))
            val focusImage2 = Image(url = "image-brand2.jpg", tags = listOf(xpTag))
            val item1 = createCartItemV2(productToken1, image = focusImage1, brandToken = brandToken1)
            val item2 = createCartItemV2(productToken2, image = focusImage2, brandToken = brandToken2)
            val focusSuggestion = ProductContentSuggestion.HeroImageSuggestion(
                image = null,
                hisModelVersion = null,
                focusModelVersion = ModelVersion.FOCUS_V2,
                focusImage = focusImage1,
            )
            val focusSuggestion2 = focusSuggestion.copy(focusImage = focusImage2)
            val suggestions = mapOf(
                productToken1 to createSuggestion(productToken1, heroImage = focusSuggestion, optionCount = 1),
                productToken2 to createSuggestion(productToken2, heroImage = focusSuggestion2, optionCount = 1),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(),
                enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V2),
            )

            val result = CartProductExperimentationDecorator.decorateWithExperiment(
                items = listOf(item1, item2),
                suggestions = suggestions,
                experiment = experiment,
                showVerticalImageryByBrand = mapOf(brandToken1 to true, brandToken2 to false),
            )

            // brand1 (vertical=true) → 3x4 XP URL
            assertThat(result[0].image?.optimizedUrl).isNotNull()
            assertThat(result[0].image?.optimizedUrl).contains("133.3p,100.0p")
            // brand2 (vertical=false) → flat path may still set optimizedUrl (xp_fastly_ prefix + 3x4 tag),
            // but 3x4 canvas params must not appear on that URL
            assertThat(result[1].image?.optimizedUrl).doesNotContain("133.3p,100.0p")
        }

        @Test
        fun `handles multiple items with different suggestions`() {
            val items = listOf(
                createCartItemV2(productToken1),
                createCartItemV2(productToken2),
            )
            val suggestions = mapOf(
                productToken1 to createSuggestion(
                    productToken = productToken1,
                    heroImage = ProductContentSuggestion.HeroImageSuggestion(
                        image = suggestedImage,
                        hisModelVersion = ModelVersion.V5,
                        focusModelVersion = null,
                    ),
                    optionCount = 1,
                ),
                productToken2 to ProductContentSuggestion(productToken = productToken2),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(ModelVersion.V5),
            )

            val result = CartProductExperimentationDecorator.decorateWithExperiment(items, suggestions, experiment)

            assertThat(result).hasSize(2)
            assertThat(result[0].image?.url).isEqualTo(suggestedImage.url)
            assertThat(result[1].image).isEqualTo(originalImage)
        }
    }

    @Nested
    @TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
    internal inner class DecorateAndAssignExperimentsTest {
        @Test
        fun `returns original items when productExperimentation returns null`() {
            val mockProductExperimentation = mockk<ListingQualityProductExperimentation>()
            val decorator = CartProductExperimentationDecorator(mockProductExperimentation)
            val items = listOf(createCartItemV2(productToken1))
            val suggestions = mapOf(
                productToken1 to createSuggestion(
                    productToken = productToken1,
                    heroImage = ProductContentSuggestion.HeroImageSuggestion(
                        image = suggestedImage,
                        hisModelVersion = ModelVersion.V5,
                        focusModelVersion = null,
                    ),
                    optionCount = 1,
                ),
            )

            every { mockProductExperimentation.getAllExperiments() } returns null

            val result = decorator.decorate(items, suggestions)

            assertThat(result).isEqualTo(items)
        }

        @Test
        fun `returns original items when experiment has no enabled experiments`() {
            val mockProductExperimentation = mockk<ListingQualityProductExperimentation>()
            val decorator = CartProductExperimentationDecorator(mockProductExperimentation)
            val items = listOf(createCartItemV2(productToken1))
            val suggestions = mapOf(
                productToken1 to createSuggestion(
                    productToken = productToken1,
                    heroImage = ProductContentSuggestion.HeroImageSuggestion(
                        image = suggestedImage,
                        hisModelVersion = ModelVersion.V5,
                        focusModelVersion = null,
                    ),
                    optionCount = 1,
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(),
                enabledFocusModelVersions = listOf(),
            )

            every { mockProductExperimentation.getAllExperiments() } returns experiment

            val result = decorator.decorate(items, suggestions)

            assertThat(result).isEqualTo(items)
        }

        @Test
        fun `returns original items when option count is not 1`() {
            val mockProductExperimentation = mockk<ListingQualityProductExperimentation>()
            val decorator = CartProductExperimentationDecorator(mockProductExperimentation)
            val items = listOf(createCartItemV2(productToken1))
            val suggestions = mapOf(
                productToken1 to createSuggestion(
                    productToken = productToken1,
                    heroImage = ProductContentSuggestion.HeroImageSuggestion(
                        image = suggestedImage,
                        hisModelVersion = ModelVersion.V5,
                        focusModelVersion = null,
                    ),
                    optionCount = 2,
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(ModelVersion.V5),
            )

            every { mockProductExperimentation.getAllExperiments() } returns experiment

            val result = decorator.decorate(items, suggestions)
            assertThat(result).isEqualTo(items)
        }

        @Test
        fun `decorates items when experiment is enabled`() {
            val mockProductExperimentation = mockk<ListingQualityProductExperimentation>()
            val decorator = CartProductExperimentationDecorator(mockProductExperimentation)
            val items = listOf(createCartItemV2(productToken1))
            val suggestions = mapOf(
                productToken1 to createSuggestion(
                    productToken = productToken1,
                    heroImage = ProductContentSuggestion.HeroImageSuggestion(
                        image = suggestedImage,
                        hisModelVersion = ModelVersion.V5,
                        focusModelVersion = null,
                    ),
                    optionCount = 1,
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(ModelVersion.V5),
            )

            every { mockProductExperimentation.getAllExperiments() } returns experiment

            val result = decorator.decorate(items, suggestions)

            assertThat(result).hasSize(1)
            assertThat(result[0].image?.url).isEqualTo(suggestedImage.url)
        }

        @Test
        fun `skips FOCUS crop on option images while still applying title decoration`() {
            val mockProductExperimentation = mockk<ListingQualityProductExperimentation>()
            val decorator = CartProductExperimentationDecorator(mockProductExperimentation)
            val optionImage = Image(token = "i_option", url = "https://example.com/option.jpg")
            val heroImage = Image(token = "i_hero", url = "https://example.com/hero.jpg")
            val items = listOf(
                createCartItemV2(productToken1, image = optionImage, name = "Original Option Name"),
                createCartItemV2(productToken2, image = heroImage, name = "Original Hero Name"),
            )
            val focusCrop = ProductContentSuggestion.FocusCrop(
                params1x1 = ProductContentSuggestion.FastlyCropParams(
                    preCrop = "776,776,x0,y0,safe",
                    canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                    bgColor = "FFFFFF",
                ),
            )
            val suggestions = mapOf(
                productToken1 to ProductContentSuggestion(
                    productToken = productToken1,
                    title = ProductContentSuggestion.TitleSuggestion(
                        byModelVersion = mapOf(TitleModelVersion.V2 to "Suggested Option Title"),
                    ),
                    focusCrops = ProductContentSuggestion.FocusCropsSuggestion(
                        byImageToken = mapOf(
                            "i_option".toToken<IMAGE>() to ProductContentSuggestion.FocusCropByModelVersion(
                                byModelVersion = mapOf(ModelVersion.FOCUS_V3_ZOOM_IN_EVEN_FURTHER to focusCrop),
                            ),
                        ),
                    ),
                    supplement = ProductContentSuggestion.Supplement(optionCount = 1),
                ),
                productToken2 to ProductContentSuggestion(
                    productToken = productToken2,
                    focusCrops = ProductContentSuggestion.FocusCropsSuggestion(
                        byImageToken = mapOf(
                            "i_hero".toToken<IMAGE>() to ProductContentSuggestion.FocusCropByModelVersion(
                                byModelVersion = mapOf(ModelVersion.FOCUS_V3_ZOOM_IN_EVEN_FURTHER to focusCrop),
                            ),
                        ),
                    ),
                    supplement = ProductContentSuggestion.Supplement(optionCount = 1),
                ),
            )
            val experiment = createExperimentationStatus(
                enabledHisModelVersions = listOf(),
                enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V3_ZOOM_IN_EVEN_FURTHER),
                enabledTitleModelVersions = listOf(TitleModelVersion.V2),
            )

            every { mockProductExperimentation.getAllExperiments() } returns experiment

            val result = decorator.decorate(
                items = items,
                suggestions = suggestions,
                optionImageIndices = setOf(0),
            )

            assertThat(result[0].image).isEqualTo(optionImage)
            assertThat(result[0].name).isEqualTo("Suggested Option Title")
            assertThat(result[1].image?.tags).anyMatch { it.startsWith("xp_fastly_1x1:") }
        }
    }

    private fun createCartItemV2(
        productToken: Token<PRODUCT>?,
        image: Image? = originalImage,
        brandToken: Token<BRAND>? = null,
        name: String = "Test Product",
    ): CartItemV2 = CartItemV2(
        token = "cart-item-token",
        brandToken = brandToken?.id ?: "brand-token",
        productToken = productToken?.id,
        productOptionToken = "option-token",
        name = name,
        image = image,
        price = moneyOf(25_00L, "USD"),
        quantity = 1L,
        type = CartItemV2.Type.SINGLE_PRODUCT,
    )

    private fun createSuggestion(
        productToken: Token<PRODUCT>,
        productHeroImage: Image? = null,
        heroImage: ProductContentSuggestion.HeroImageSuggestion? = null,
        optionCount: Int? = null,
    ): ProductContentSuggestion = ProductContentSuggestion(
        productToken = productToken,
        productHeroImage = productHeroImage,
        heroImage = heroImage,
        supplement = optionCount?.let { ProductContentSuggestion.Supplement(optionCount = it) },
    )

    private fun createExperimentationStatus(
        enabledHisModelVersions: List<ModelVersion> = listOf(ModelVersion.V5),
        enabledFocusModelVersions: List<ModelVersion> = listOf(),
        enabledTitleModelVersions: List<TitleModelVersion> = listOf(),
    ): ExperimentationStatus = ExperimentationStatus(
        retailerToken = retailerToken,
        enabledHisModelVersions = enabledHisModelVersions,
        enabledFocusModelVersions = enabledFocusModelVersions,
        enabledTitleModelVersions = enabledTitleModelVersions,
    )
}
