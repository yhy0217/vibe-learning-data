package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.images.selectPrimaryImage
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_LIVE_PRODUCT
import com.faire.product_listing_quality.suggestion.PdpSectionsSuggestionTestFixtures.CONTRACT_SUGGESTION
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FastlyCropParams
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCrop
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropByModelVersion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropsSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.PdpSectionsSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.ProductMarkdownDescription
import com.faire.product_listing_quality.suggestion.ProductSuggestionModelVersions
import com.faire.product_listing_quality.suggestion.SuggestionApplicabilityContext
import com.faire.product_listing_quality.suggestion.filter
import com.faire.product_listing_quality.suggestion.toApplicableForTest
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HigherResReplacementRecommendation
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_HIS_BANDIT_V2_RETAILER_EXPERIENCE_260902
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_PRODUCT_ATTRIBUTE_FORMATTING_V1_261016
import com.faire.settings.definitions.ExperimentSetting
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.DescriptionRecommendation.ModelVersion as DescriptionModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.EnrichedImagesRecommendation.ModelVersion as EnrichedImagesModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.MarkdownDescriptionRecommendation.ModelVersion as MarkdownModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.PdpSectionsRecommendation.ModelVersion as PdpSectionsModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation.ModelVersion as TitleModelVersion

private const val DESCRIPTION_TEXT = "Description"
private const val ENRICHED_IMAGE_URL = "https://example.com/enriched.jpg"
private const val MARKDOWN_DESCRIPTION_TEXT = "**Markdown**"
private const val ORIGINAL_PLAINTEXT_DESCRIPTION = "Markdown"
private const val ORIGINAL_IMAGE_URL = "https://example.com/original.jpg"
private const val HIGHER_RES_IMAGE_URL = "https://example.com/higher-res.jpg"
private const val TITLE_V2_TEXT = "V2 title"
private const val HERO_IMAGE_TOKEN = "i_hero"
private const val GALLERY_IMAGE_TOKEN = "i_gallery"
private const val OPTION_IMAGE_TOKEN = "i_option"
private val ASSIGNED_EXPERIMENT_SETTING = ENABLE_HIS_BANDIT_V2_RETAILER_EXPERIENCE_260902
private val PDP_SECTIONS_MODEL_VERSION = PdpSectionsModelVersion.FORMATTED_ATTRIBUTES_V1
private val CROP_1X1 = FastlyCropParams(
    preCrop = "776,776,x0,y0,safe",
    canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
    bgColor = "FFFFFF",
)

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class ListingQualitySettingsToAssignProducerTest {
    private val listingQualityProductExperimentation = mockk<ListingQualityProductExperimentation>()

    private val producer = ListingQualitySettingsToAssignProducer(
        listingQualityProductExperimentation = listingQualityProductExperimentation,
    )

    private val productToken: Token<PRODUCT> = Token.generate()

    @BeforeEach
    fun setUp() {
        every { listingQualityProductExperimentation.getCurrentExperiments(any(), any()) } returns setOf()
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus()
    }

    @Test
    fun `returns no settings when there is no experiment even if the suggestion has Pincer`() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns null

        val settings = producer.produces(
            productToken = productToken,
            applicableSuggestion = pincerSuggestion().toApplicableForTest(),
            visuals = PdpProduct.Visuals(
                images = listOf(Image(url = ORIGINAL_IMAGE_URL)),
                showVerticalImage = false,
            ),
            product = Product(),
            clientRendersVerticalImagery = true,
        ).settings

        assertThat(settings).isEmpty()
        io.mockk.verify(exactly = 0) { listingQualityProductExperimentation.getCurrentExperiments(any(), any()) }
    }

    @Test
    fun `returns the experiments the assignment lookup resolved`() {
        every {
            listingQualityProductExperimentation.getCurrentExperiments(any(), any())
        } returns setOf(ASSIGNED_EXPERIMENT_SETTING)

        val settings = producer.produces(
            productToken = productToken,
            applicableSuggestion = ProductContentSuggestion(productToken = productToken).toApplicableForTest(),
            visuals = PdpProduct.Visuals(),
            product = Product(),
            clientRendersVerticalImagery = true,
        ).settings

        assertThat(settings).containsExactly(ASSIGNED_EXPERIMENT_SETTING)
    }

    @Test
    fun `resolver assignment includes FOCUS for focusCrops-only hero`() {
        val suggestion = ProductContentSuggestion(
            productToken = productToken,
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(HERO_IMAGE_TOKEN.toToken<IMAGE>() to heroFocusCrop()),
            ),
        )
        val visuals = PdpProduct.Visuals(
            images = listOf(Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO)),
        )

        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = suggestion,
            visuals = visuals,
            experiment = experimentationStatus().copy(
                enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V3_WB_NON_APPAREL),
            ),
        )

        with(modelVersions) {
            assertThat(focusModelVersions).containsExactly(ModelVersion.FOCUS_V3_WB_NON_APPAREL)
            assertThat(hisModelVersions).isEmpty()
        }
    }

    @Test
    fun `resolver assignment prefers hero FOCUS over HIS`() {
        val suggestion = ProductContentSuggestion(
            productToken = productToken,
            heroImage = ProductContentSuggestion.HeroImageSuggestion(
                image = Image(url = "https://example.com/his.jpg"),
                hisModelVersion = ModelVersion.HIS_BANDIT_V2,
                focusModelVersion = null,
            ),
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(HERO_IMAGE_TOKEN.toToken<IMAGE>() to heroFocusCrop()),
            ),
        )
        val visuals = PdpProduct.Visuals(
            images = listOf(Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO)),
        )

        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = suggestion,
            visuals = visuals,
            experiment = experimentationStatus().copy(
                enabledHisModelVersions = listOf(ModelVersion.HIS_BANDIT_V2),
                enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V3_WB_NON_APPAREL),
            ),
        )

        with(modelVersions) {
            assertThat(focusModelVersions).containsExactly(ModelVersion.FOCUS_V3_WB_NON_APPAREL)
            assertThat(hisModelVersions).isEmpty()
        }
    }

    @Test
    fun `resolver assignment prefers Pincer over HIS and FOCUS`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = pincerSuggestion(),
            visuals = PdpProduct.Visuals(
                images = listOf(Image(url = ORIGINAL_IMAGE_URL)),
                showVerticalImage = false,
            ),
            experiment = experimentationWithPincerEnabled(),
        )

        with(modelVersions) {
            assertThat(higherResReplacementModelVersions).containsExactly(
                HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
            )
            assertThat(hisModelVersions).isEmpty()
            assertThat(focusModelVersions).isEmpty()
        }
    }

    @Test
    fun `resolver assignment still looks up without a retailer token`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = pincerSuggestion(),
            visuals = PdpProduct.Visuals(images = listOf(Image(url = ORIGINAL_IMAGE_URL))),
            experiment = experimentationWithPincerEnabled().copy(retailerToken = null),
        )

        with(modelVersions) {
            assertThat(higherResReplacementModelVersions).containsExactly(
                HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
            )
            assertThat(hisModelVersions).isEmpty()
            assertThat(focusModelVersions).isEmpty()
        }
    }

    @Test
    fun `drops HIS from assignment when Pincer treatment can replace the PDP hero`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            visuals = PdpProduct.Visuals(
                images = listOf(Image(url = ORIGINAL_IMAGE_URL)),
                showVerticalImage = false,
            ),
            experiment = experimentationWithPincerEnabled(),
        )

        assertThat(modelVersions.hisModelVersions).isEmpty()
    }

    @Test
    fun `keeps HIS in assignment when the PDP hero no longer matches Pincer`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            visuals = PdpProduct.Visuals(
                images = listOf(Image(url = "https://example.com/updated.jpg")),
                showVerticalImage = false,
            ),
            experiment = experimentationWithPincerEnabled(),
        )

        with(modelVersions) {
            assertThat(hisModelVersions).containsExactly(ModelVersion.HIS_BANDIT_V2)
            assertThat(higherResReplacementModelVersions).isEmpty()
        }
    }

    @Test
    fun `includes non-hero FOCUS when a gallery photo has that version`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = galleryNonHeroSuggestion(),
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO),
                    Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
                ),
            ),
        )

        with(modelVersions) {
            assertThat(nonHeroFocusModelVersions).containsExactly(ModelVersion.FOCUS_NON_HERO_V1)
            assertThat(focusModelVersions).isEmpty()
        }
    }

    @Test
    fun `includes non-hero FOCUS when an option photo has that version`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = optionNonHeroSuggestion(),
            visuals = PdpProduct.Visuals(
                images = listOf(Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO)),
            ),
            product = Product(
                options = listOf(
                    ProductOption(
                        images = listOf(Image(token = OPTION_IMAGE_TOKEN, type = Image.Type.PRODUCT_OPTION)),
                    ),
                ),
            ),
        )

        assertThat(modelVersions.nonHeroFocusModelVersions).containsExactly(ModelVersion.FOCUS_NON_HERO_V1)
    }

    @Test
    fun `does not include non-hero FOCUS when a gallery crop is not on shown images`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = galleryNonHeroSuggestion(),
            visuals = PdpProduct.Visuals(
                images = listOf(Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO)),
            ),
        )

        assertThat(modelVersions.nonHeroFocusModelVersions).isEmpty()
    }

    @Test
    fun `does not include non-hero FOCUS when the applicable suggestion has none`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = ProductContentSuggestion(
                productToken = productToken,
                focusCrops = FocusCropsSuggestion(
                    byImageToken = mapOf(HERO_IMAGE_TOKEN.toToken<IMAGE>() to heroFocusCrop()),
                ),
            ),
            visuals = PdpProduct.Visuals(
                images = listOf(Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO)),
            ),
        )

        assertThat(modelVersions.nonHeroFocusModelVersions).isEmpty()
    }

    @Test
    fun `does not include hero FOCUS experiments from a gallery token`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = ProductContentSuggestion(
                productToken = productToken,
                focusCrops = FocusCropsSuggestion(
                    byImageToken = mapOf(
                        GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to FocusCropByModelVersion(
                            byModelVersion = mapOf(
                                ModelVersion.FOCUS_V3_WB_NON_APPAREL to FocusCrop(params1x1 = CROP_1X1),
                            ),
                        ),
                    ),
                ),
            ),
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO),
                    Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
                ),
            ),
        )

        with(modelVersions) {
            assertThat(nonHeroFocusModelVersions).isEmpty()
            assertThat(focusModelVersions).isEmpty()
        }
    }

    @Test
    fun `assigns hero FOCUS from the hero independently of non-hero FOCUS on a gallery photo`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = ProductContentSuggestion(
                productToken = productToken,
                focusCrops = FocusCropsSuggestion(
                    byImageToken = mapOf(
                        HERO_IMAGE_TOKEN.toToken<IMAGE>() to FocusCropByModelVersion(
                            byModelVersion = mapOf(
                                ModelVersion.FOCUS_V3_WB_NON_APPAREL to FocusCrop(params1x1 = CROP_1X1),
                            ),
                        ),
                        GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop(),
                    ),
                ),
            ),
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO),
                    Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
                ),
            ),
        )

        with(modelVersions) {
            assertThat(focusModelVersions).containsExactly(ModelVersion.FOCUS_V3_WB_NON_APPAREL)
            assertThat(nonHeroFocusModelVersions).containsExactly(ModelVersion.FOCUS_NON_HERO_V1)
        }
    }

    @Test
    fun `text resolver assignment assigns attributes formatting for pdp_sections treatment`() {
        val settings = pdpSectionsSettingsToAssign(
            experiment = experimentationStatus().copy(
                enabledPdpSectionsModelVersions = listOf(PDP_SECTIONS_MODEL_VERSION),
            ),
        )

        assertThat(settings).containsExactly(ENABLE_PRODUCT_ATTRIBUTE_FORMATTING_V1_261016)
    }

    @Test
    fun `text resolver assignment assigns attributes formatting for pdp_sections control`() {
        val settings = pdpSectionsSettingsToAssign(
            experiment = experimentationStatus(),
        )

        assertThat(settings).containsExactly(ENABLE_PRODUCT_ATTRIBUTE_FORMATTING_V1_261016)
    }

    @Test
    fun `text resolver assignment skips attributes formatting for an invalid pdp_sections suggestion`() {
        val settings = pdpSectionsSettingsToAssign(
            experiment = experimentationStatus().copy(
                enabledPdpSectionsModelVersions = listOf(PDP_SECTIONS_MODEL_VERSION),
            ),
            pdpSections = CONTRACT_SUGGESTION.copy(sections = listOf()),
        )

        assertThat(settings).isEmpty()
    }

    @Test
    fun `text resolver assignment includes treatment versions and independent domains`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            experiment = experimentationWithTextTreatmentEnabled(),
            suggestion = textSuggestion(),
            visuals = PdpProduct.Visuals(),
            currentPlaintextDescription = ORIGINAL_PLAINTEXT_DESCRIPTION,
        )

        with(modelVersions) {
            assertThat(titleModelVersions).containsExactly(TitleModelVersion.V2)
            assertThat(markdownDescriptionModelVersions)
                .containsExactly(MarkdownModelVersion.MARKDOWN_DESCRIPTION_V1)
            assertThat(descriptionModelVersions).containsExactly(DescriptionModelVersion.DESCRIPTION_FORMATTING_V1)
            assertThat(enrichedImagesModelVersions).containsExactly(EnrichedImagesModelVersion.PIE_V1)
        }
    }

    @Test
    fun `text resolver assignment includes control versions and independent domains`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            experiment = experimentationStatus(),
            suggestion = textSuggestion(),
            visuals = PdpProduct.Visuals(),
            currentPlaintextDescription = ORIGINAL_PLAINTEXT_DESCRIPTION,
        )

        with(modelVersions) {
            assertThat(titleModelVersions).containsExactly(TitleModelVersion.V2)
            assertThat(markdownDescriptionModelVersions)
                .containsExactly(MarkdownModelVersion.MARKDOWN_DESCRIPTION_V1)
            assertThat(descriptionModelVersions).containsExactly(DescriptionModelVersion.DESCRIPTION_FORMATTING_V1)
            assertThat(enrichedImagesModelVersions).containsExactly(EnrichedImagesModelVersion.PIE_V1)
        }
    }

    @Test
    fun `image resolver assignment omits PIE without a retailer`() {
        val modelVersions = modelVersionsPassedToAssignmentLookup(
            suggestion = textSuggestion(),
            visuals = PdpProduct.Visuals(),
            experiment = experimentationStatus().copy(retailerToken = null),
            currentPlaintextDescription = ORIGINAL_PLAINTEXT_DESCRIPTION,
        )

        assertThat(modelVersions.enrichedImagesModelVersions).isEmpty()
    }

    @Test
    fun `assigns 1x1 non-hero FOCUS on a vertical product only when the client renders it 1x1`() {
        val verticalVisuals = PdpProduct.Visuals(
            images = listOf(
                Image(token = HERO_IMAGE_TOKEN, type = Image.Type.HERO),
                Image(token = GALLERY_IMAGE_TOKEN, type = Image.Type.PRODUCT),
            ),
            showVerticalImage = true,
        )

        val squareClient = modelVersionsPassedToAssignmentLookup(
            suggestion = galleryNonHeroSuggestion(),
            visuals = verticalVisuals,
            clientRendersVerticalImagery = false,
        )
        val verticalClient = modelVersionsPassedToAssignmentLookup(
            suggestion = galleryNonHeroSuggestion(),
            visuals = verticalVisuals,
            clientRendersVerticalImagery = true,
        )

        assertThat(squareClient.nonHeroFocusModelVersions).containsExactly(ModelVersion.FOCUS_NON_HERO_V1)
        assertThat(verticalClient.nonHeroFocusModelVersions).isEmpty()
    }

    private fun modelVersionsPassedToAssignmentLookup(
        visuals: PdpProduct.Visuals,
        suggestion: ProductContentSuggestion = pincerSuggestion(),
        product: Product = Product(),
        experiment: ExperimentationStatus = experimentationStatus(),
        currentPlaintextDescription: String? = null,
        clientRendersVerticalImagery: Boolean = true,
    ): ProductSuggestionModelVersions {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experiment
        val modelVersions = mutableListOf<ProductSuggestionModelVersions>()
        every {
            listingQualityProductExperimentation.getCurrentExperiments(capture(modelVersions), any())
        } returns setOf()

        producer.produces(
            productToken = productToken,
            applicableSuggestion = suggestion.filter(
                applicabilityContext(visuals, currentPlaintextDescription, clientRendersVerticalImagery),
            ),
            visuals = visuals,
            product = product,
            clientRendersVerticalImagery = clientRendersVerticalImagery,
        )

        return modelVersions.single()
    }

    private fun pdpSectionsSettingsToAssign(
        experiment: ExperimentationStatus,
        pdpSections: PdpSectionsSuggestion = CONTRACT_SUGGESTION,
    ): List<ExperimentSetting<*, *>> {
        val visuals = PdpProduct.Visuals()
        val suggestion = ProductContentSuggestion(
            productToken = productToken,
            pdpSections = pdpSections,
        )
        every {
            listingQualityProductExperimentation.getAllExperiments()
        } returns experiment
        every {
            listingQualityProductExperimentation.getCurrentExperiments(any(), any())
        } answers {
            ListingQualityProductExperimentation.PDP_SECTIONS_XP_MODEL_VERSION_MAP
                .filterValues { it in firstArg<ProductSuggestionModelVersions>().pdpSectionsModelVersions }
                .keys
        }

        return producer.produces(
            productToken = productToken,
            applicableSuggestion = PdpSectionsSuggestionTestFixtures.applicableOnPdp(
                suggestion = suggestion,
                product = CONTRACT_LIVE_PRODUCT,
                localeKey = LocaleKey.ENGLISH,
            ),
            visuals = visuals,
            product = CONTRACT_LIVE_PRODUCT,
            clientRendersVerticalImagery = true,
        ).settings
    }

    private fun galleryNonHeroSuggestion(): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(GALLERY_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop()),
            ),
        )
    }

    private fun optionNonHeroSuggestion(): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(OPTION_IMAGE_TOKEN.toToken<IMAGE>() to nonHeroCrop()),
            ),
        )
    }

    private fun nonHeroCrop(): FocusCropByModelVersion {
        return FocusCropByModelVersion(
            byModelVersion = mapOf(ModelVersion.FOCUS_NON_HERO_V1 to FocusCrop(params1x1 = CROP_1X1)),
        )
    }

    private fun heroFocusCrop(): FocusCropByModelVersion {
        return FocusCropByModelVersion(
            byModelVersion = mapOf(ModelVersion.FOCUS_V3_WB_NON_APPAREL to FocusCrop(params1x1 = CROP_1X1)),
        )
    }

    private fun experimentationWithPincerEnabled(): ExperimentationStatus {
        return ExperimentationStatus(
            retailerToken = Token.generate<RETAILER>(),
            enabledHisModelVersions = listOf(),
            enabledFocusModelVersions = listOf(),
            enabledHigherResReplacementModelVersions =
            listOf(HigherResReplacementRecommendation.ModelVersion.PINCER_V1),
        )
    }

    private fun experimentationWithTextTreatmentEnabled(): ExperimentationStatus {
        return ExperimentationStatus(
            retailerToken = Token.generate<RETAILER>(),
            enabledHisModelVersions = listOf(),
            enabledFocusModelVersions = listOf(),
            enabledTitleModelVersions = listOf(TitleModelVersion.V2),
            enabledMarkdownDescriptionModelVersions = listOf(MarkdownModelVersion.MARKDOWN_DESCRIPTION_V1),
        )
    }

    private fun experimentationStatus(): ExperimentationStatus = ExperimentationStatus(
        retailerToken = Token.generate<RETAILER>(),
        enabledHisModelVersions = listOf(),
        enabledFocusModelVersions = listOf(),
    )

    private fun pincerSuggestion(): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            heroImage = ProductContentSuggestion.HeroImageSuggestion(
                image = Image(url = ORIGINAL_IMAGE_URL),
                hisModelVersion = ModelVersion.HIS_BANDIT_V2,
                focusModelVersion = null,
            ),
            higherResReplacement = ProductContentSuggestion.HigherResReplacementSuggestion(
                originalImageUrl = ORIGINAL_IMAGE_URL,
                replacementImageUrl = HIGHER_RES_IMAGE_URL,
            ),
        )
    }

    private fun textSuggestion(): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = productToken,
            title = ProductContentSuggestion.TitleSuggestion(
                byModelVersion = mapOf(TitleModelVersion.V2 to TITLE_V2_TEXT),
            ),
            markdownDescription = ProductMarkdownDescription(
                markdownText = MARKDOWN_DESCRIPTION_TEXT,
                originalPlaintextDescription = ORIGINAL_PLAINTEXT_DESCRIPTION,
                localeKey = LocaleKey.ENGLISH,
                modelVersion = MarkdownModelVersion.MARKDOWN_DESCRIPTION_V1,
            ),
            description = ProductContentSuggestion.ProductDescription(
                text = DESCRIPTION_TEXT,
                modelVersion = DescriptionModelVersion.DESCRIPTION_FORMATTING_V1,
            ),
            enrichedImages = ProductContentSuggestion.EnrichedImagesSuggestion(
                images = listOf(Image(url = ENRICHED_IMAGE_URL)),
                modelVersion = EnrichedImagesModelVersion.PIE_V1,
            ),
        )
    }

    private fun applicabilityContext(
        visuals: PdpProduct.Visuals,
        currentPlaintextDescription: String? = null,
        clientRendersVerticalImagery: Boolean = true,
    ): SuggestionApplicabilityContext {
        return SuggestionApplicabilityContext(
            localeKey = LocaleKey.ENGLISH,
            currentPlaintextDescription = currentPlaintextDescription,
            currentImage = visuals.images.selectPrimaryImage(),
            toVertical = visuals.showVerticalImage == true && clientRendersVerticalImagery,
            isVerticalInCatNav = false,
        )
    }
}
