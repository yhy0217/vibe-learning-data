package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.FakeRetailerSessionData
import com.faire.images.to1x1Image
import com.faire.images.to3x4Image
import com.faire.localization.LocaleKey
import com.faire.pdp.information_sections.GroupSectionType
import com.faire.product_listing_quality.ExperimentationStatus
import com.faire.product_listing_quality.ListingQualityProductExperimentation
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FastlyCropParams
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCrop
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropByModelVersion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion.FocusCropsSuggestion
import com.faire.product_listing_quality.suggestion.ProductExperimentationDecorator.Surface
import com.faire.product_listing_quality.suggestion.RecordingAppliedSuggestionRecorder
import com.faire.product_listing_quality.suggestion.SuggestionCandidate
import com.faire.product_listing_quality.suggestion.toApplicableForTest
import com.faire.proto.data.Image
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductPageResponse.PdpProduct
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSectionGroup
import com.faire.proto.data.ProductPageResponse.PdpProduct.Details.ProductInformationSubSection
import com.faire.proto.data.UserTranslatedString
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.DescriptionRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.EnrichedImagesRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HigherResReplacementRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.MarkdownDescriptionRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_FOCUS_NON_HERO_APPLY_260928
import com.faire.settings.CoreProductListingQualitySettings.ENABLE_UNICODE_BOLD_STRIPPING_FOR_MARKDOWN_DESCRIPTION_CANDIDATES_260824
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val PRODUCT_TOKEN = "p_123456".toToken<PRODUCT>()
private val RETAILER_TOKEN = Token.generate<RETAILER>()
private const val OPTION_TOKEN = "po_white"
private const val STALE_URL = "https://cdn.faire.com/fastly/stale-original.jpeg"
private const val PINCER_URL = "https://cdn.faire.com/fastly/pincer.jpeg"
private const val COLOR_LIGHTING_URL = "https://cdn.faire.com/fastly/color-lighting.jpeg"
private const val CURRENT_HERO_URL = "https://cdn.faire.com/fastly/brand-new-hero.jpeg"
private const val HERO_TOKEN = "i_hero"
private const val GALLERY_TOKEN = "i_gallery"
private const val GALLERY_URL = "https://cdn.faire.com/fastly/gallery.jpeg"
private const val HIS_TOKEN = "i_his"
private const val HIS_URL = "https://cdn.faire.com/fastly/his.jpeg"
private const val OPTION_URL = "https://cdn.faire.com/fastly/option.jpeg"
private const val REQUEST_ID = "request-id"
private const val PIE_URL = "https://cdn.faire.com/fastly/enriched.jpeg"
private const val AUTO_CROP_1X1_TAG = "auto_image_crop_1x1: {\"height\":868,\"width\":869,\"x\":51,\"y\":0}"
private const val AUTO_CROP_3X4_TAG = "auto_image_crop_3x4: {\"height\":868,\"width\":651,\"x\":0,\"y\":0}"
private const val CLOUDINARY_CROP_FILL_TAG = "cloudinary_crop_fill"
private const val MARKDOWN_FINGERPRINT = "𝗳eatures"
private const val MARKDOWN_DISPLAY_TEXT = "𝗙eatures"

/**
 * The replacement applied to the remaining images is keyed off the *pre-decoration* hero. Reading the hero after
 * decoration instead compiles cleanly, so that ordering is pinned rather than left implicit — by the matching case
 * below, which is the one that discriminates: the hero swap moves the hero onto the replacement URL, so a check
 * against the decorated hero no longer matches the suggestion's original URL and the option images silently keep the
 * duplicate. The stale case covers the complementary direction, that a declined suggestion does not leak.
 */
@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class PdpProductExperimentationDecoratorTest {
    private val listingQualityProductExperimentation = mockk<ListingQualityProductExperimentation>()
    private val settings = mockk<Settings>(relaxed = true)
    private val retailerSessionData = FakeRetailerSessionData(RETAILER_TOKEN)

    private val recorder = RecordingAppliedSuggestionRecorder()

    private val decorator = PdpProductExperimentationDecorator(
        listingQualityProductExperimentation = listingQualityProductExperimentation,
        settings = settings,
        appliedSuggestionRecorder = recorder,
    )

    @BeforeEach
    fun setUp() {
        every { settings.get(retailerSessionData, ENABLE_FOCUS_NON_HERO_APPLY_260928) } returns false
    }

    @Test
    fun `rewrites the hero and the option images when the Pincer suggestion matches the current hero`() {
        enablePincer()
        val product = productWith(
            heroUrl = STALE_URL,
            optionImageUrl = STALE_URL,
        )

        val result = decorate(product, pincerSuggestionFrom(STALE_URL))

        assertThat(result.visuals!!.images.single().url).isEqualTo(PINCER_URL)
        assertThat(result.options.getValue(OPTION_TOKEN).images.single().url).isEqualTo(PINCER_URL)
    }

    @Test
    fun `swaps remaining images to replacementImage url not empty string when replacementImageUrl is blank`() {
        enableColorLighting()
        val product = productWith(
            heroUrl = STALE_URL,
            optionImageUrl = STALE_URL,
        )

        val result = decorate(product, colorLightingSuggestionFrom(STALE_URL))

        assertThat(result.visuals!!.images.single().url).isEqualTo(COLOR_LIGHTING_URL)
        assertThat(result.options.getValue(OPTION_TOKEN).images.single().url).isEqualTo(COLOR_LIGHTING_URL)
        assertThat(result.visuals!!.images.single().url).isNotEqualTo("")
        assertThat(result.options.getValue(OPTION_TOKEN).images.single().url).isNotEqualTo("")
    }

    @Test
    fun `rebuilds the 1x1 crop URL on a gallery copy of the hero swapped to the color and lighting URL`() {
        enableColorLighting()
        val galleryCopyOfHero = Image(token = GALLERY_TOKEN, url = STALE_URL, tags = listOf(AUTO_CROP_1X1_TAG))
        val product = productWithGalleryImage(heroUrl = STALE_URL, galleryImage = galleryCopyOfHero)

        val result = decorate(product, colorLightingSuggestionFrom(STALE_URL))

        with(result.visuals!!.images.single { it.token == GALLERY_TOKEN }) {
            assertThat(url).isEqualTo(COLOR_LIGHTING_URL)
            assertThat(optimizedUrl)
                .isEqualTo(galleryCopyOfHero.copy(url = COLOR_LIGHTING_URL).to1x1Image().optimizedUrl)
                .contains("precrop=869,868,x51,y0")
        }
    }

    @Test
    fun `rebuilds the 3x4 crop URL on a gallery copy of the hero swapped to the color and lighting URL`() {
        enableColorLighting()
        val galleryCopyOfHero = Image(token = GALLERY_TOKEN, url = STALE_URL, tags = listOf(AUTO_CROP_3X4_TAG))
        val product = productWithGalleryImage(
            heroUrl = STALE_URL,
            galleryImage = galleryCopyOfHero,
            showVerticalImage = true,
        )

        val result = decorate(product, colorLightingSuggestionFrom(STALE_URL))

        with(result.visuals!!.images.single { it.token == GALLERY_TOKEN }) {
            assertThat(url).isEqualTo(COLOR_LIGHTING_URL)
            assertThat(optimizedUrl)
                .isEqualTo(galleryCopyOfHero.copy(url = COLOR_LIGHTING_URL).to3x4Image().optimizedUrl)
                .contains("precrop=651,868,x0,y0")
        }
    }

    @Test
    fun `rebuilds the 1x1 crop URL on a vertical product's gallery copy when the client renders it square`() {
        enableColorLighting()
        val galleryCopyOfHero = Image(
            token = GALLERY_TOKEN,
            url = STALE_URL,
            tags = listOf(AUTO_CROP_1X1_TAG, AUTO_CROP_3X4_TAG),
        )
        val product = productWithGalleryImage(
            heroUrl = STALE_URL,
            galleryImage = galleryCopyOfHero,
            showVerticalImage = true,
        )

        val result = decorate(product, colorLightingSuggestionFrom(STALE_URL), servesVerticalImagery = false)

        with(result.visuals!!.images.single { it.token == GALLERY_TOKEN }) {
            assertThat(url).isEqualTo(COLOR_LIGHTING_URL)
            assertThat(optimizedUrl)
                .isEqualTo(galleryCopyOfHero.copy(url = COLOR_LIGHTING_URL).to1x1Image().optimizedUrl)
                .contains("precrop=869,868,x51,y0")
        }
    }

    // The brand replaced the hero after the suggestion was generated, so the hero swap declines it. The option image
    // still carries the stale URL, and must be left alone rather than rewritten off the decorated hero.
    @Test
    fun `leaves the option images alone when the Pincer suggestion is stale for the current hero`() {
        enablePincer()
        val product = productWith(
            heroUrl = CURRENT_HERO_URL,
            optionImageUrl = STALE_URL,
        )

        val result = decorate(product, pincerSuggestionFrom(STALE_URL))

        assertThat(result.visuals!!.images.single().url).isEqualTo(CURRENT_HERO_URL)
        assertThat(result.options.getValue(OPTION_TOKEN).images.single().url).isEqualTo(STALE_URL)
    }

    @Test
    fun `returns the product untouched when no experiment is enabled for the retailer`() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns null
        val product = productWith(heroUrl = STALE_URL, optionImageUrl = STALE_URL)

        val result = decorate(product, pincerSuggestionFrom(STALE_URL))

        assertThat(result).isEqualTo(product)
    }

    @Test
    fun `records the applied Pincer once for the product with the request id`() {
        enablePincer()
        val product = productWith(heroUrl = STALE_URL, optionImageUrl = STALE_URL)

        decorate(product, pincerSuggestionFrom(STALE_URL))

        with(recorder.calls.single()) {
            assertThat(productToken).isEqualTo(PRODUCT_TOKEN)
            assertThat(surface).isEqualTo(Surface.PDP)
            assertThat(requestId).isEqualTo(REQUEST_ID)
            assertThat(candidates.map { it.type to it.reason }).containsExactly(
                SuggestionCandidate.Type.HIGHER_RES_REPLACEMENT to SuggestionCandidate.Reason.APPLIED,
            )
        }
    }

    @Test
    fun `records PIE candidates from the image resolver when decoration is on`() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledEnrichedImagesModelVersions = listOf(EnrichedImagesRecommendation.ModelVersion.PIE_V1),
        )
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL)
        val suggestion = ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            enrichedImages = ProductContentSuggestion.EnrichedImagesSuggestion(
                images = listOf(Image(url = PIE_URL)),
                modelVersion = EnrichedImagesRecommendation.ModelVersion.PIE_V1,
            ),
        )

        val result = decorate(product, suggestion)

        assertThat(result.visuals!!.images.map { it.url }).contains(PIE_URL)
        assertThat(result.visuals!!.images.single { it.url == PIE_URL }.tags)
            .containsExactly("PIE_V1")
        assertThat(recorder.calls.single().candidates).containsExactly(
            SuggestionCandidate(
                type = SuggestionCandidate.Type.PIE,
                modelVersion = EnrichedImagesRecommendation.ModelVersion.PIE_V1.name,
                variant = SuggestionCandidate.Variant.TREATMENT,
                outcome = SuggestionCandidate.Outcome.RENDERED,
                reason = SuggestionCandidate.Reason.APPLIED,
                assign = true,
            ),
        )
    }

    @Test
    fun `records markdown as not rendered by precedence when both description experiments apply`() {
        every { settings.get(ENABLE_UNICODE_BOLD_STRIPPING_FOR_MARKDOWN_DESCRIPTION_CANDIDATES_260824) } returns false
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledDescriptionModelVersions = listOf(DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1),
            enabledMarkdownDescriptionModelVersions = listOf(
                MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1,
            ),
        )
        val originalDescription = UserTranslatedString("old description")
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL).copy(
            details = Details(description = originalDescription),
        )
        val suggestion = ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            description = ProductContentSuggestion.ProductDescription(
                text = "new description",
                modelVersion = DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1,
            ),
            markdownDescription = ProductContentSuggestion.ProductMarkdownDescription(
                markdownText = "**new description**",
                originalPlaintextDescription = "old description",
                localeKey = LocaleKey.ENGLISH,
                modelVersion = MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1,
            ),
        )

        val result = decorate(product, suggestion)

        assertThat(result.details!!.description).isEqualTo(originalDescription)
        assertThat(recorder.calls.single().candidates).containsExactly(
            SuggestionCandidate(
                type = SuggestionCandidate.Type.MARKDOWN_DESCRIPTION,
                modelVersion = MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1.name,
                variant = SuggestionCandidate.Variant.TREATMENT,
                outcome = SuggestionCandidate.Outcome.NOT_RENDERED,
                reason = SuggestionCandidate.Reason.PRECEDENCE,
                assign = false,
            ),
        )
    }

    @Test
    fun `strips unicode bold for an applicable markdown candidate even when formatted copy differs`() {
        enableMarkdownCandidateBoldStripping()
        val product = productWithMarkdownCandidateDescription()

        val result = decorate(product, markdownDescriptionSuggestion(), localeKey = LocaleKey.ENGLISH)

        assertThat(result.details!!.description).isEqualTo(UserTranslatedString(translated = "Features"))
    }

    @Test
    fun `preserves unicode bold when the applicability filter dropped markdown`() {
        enableMarkdownCandidateBoldStripping()
        val product = productWithMarkdownCandidateDescription()

        val result = decorate(product, ProductContentSuggestion(productToken = PRODUCT_TOKEN))

        assertThat(result.details!!.description).isEqualTo(product.details!!.description)
    }

    @Test
    fun `preserves unicode bold outside English even with an applicable markdown candidate`() {
        enableMarkdownCandidateBoldStripping()
        val product = productWithMarkdownCandidateDescription()

        val result = decorate(product, markdownDescriptionSuggestion(), localeKey = LocaleKey.FRENCH)

        assertThat(result.details!!.description).isEqualTo(product.details!!.description)
    }

    @Test
    fun `does not record when applied suggestion recording is off`() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledHigherResReplacementModelVersions = listOf(
                HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
            ),
        ).copy(useAppliedSuggestionRecording = false)
        val product = productWith(heroUrl = STALE_URL, optionImageUrl = STALE_URL)

        val result = decorate(product, pincerSuggestionFrom(STALE_URL))

        assertThat(result.visuals!!.images.single().url).isEqualTo(PINCER_URL)
        assertThat(recorder.calls).isEmpty()
    }

    // The description suggestion has to land on the DESCRIPTION subsection of the PRODUCT_INFORMATION group, matched
    // by GroupSectionType's name. That enum lives in layout-migrating-pdp, so this is the one assertion that depends
    // on the group type resolving rather than silently matching nothing.
    @Test
    fun `applies the description suggestion to the product-information section group`() {
        enableDescription()
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL).copy(
            details = Details(
                description = UserTranslatedString("old description"),
                productInformationSectionGroups = listOf(
                    ProductInformationSectionGroup(
                        type = GroupSectionType.PRODUCT_INFORMATION.name,
                        sections = listOf(
                            ProductInformationSubSection(
                                type = ProductInformationSubSection.Type.DESCRIPTION,
                                entries = listOf(
                                    ProductInformationSubSection.ProductInformationSubSectionEntry(
                                        text = UserTranslatedString("old description"),
                                    ),
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )

        val result = decorate(
            product,
            ProductContentSuggestion(
                productToken = PRODUCT_TOKEN,
                description = ProductContentSuggestion.ProductDescription(
                    text = "new description",
                    modelVersion = DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1,
                ),
            ),
        )

        assertThat(result.details!!.description?.translated).isEqualTo("new description")
        assertThat(
            result.details!!.productInformationSectionGroups.single().sections.single().entries.single().text?.translated,
        ).isEqualTo("new description")
    }

    @Test
    fun `applies Dynamo FOCUS-only crops when focusCrops is present and FOCUS is enabled`() {
        enableFocus()
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL)

        val result = decorate(product, dynamoFocusOnlySuggestion())

        val decoratedHero = result.visuals!!.images.single()
        assertThat(decoratedHero.token).isEqualTo(HERO_TOKEN)
        assertThat(decoratedHero.url).isEqualTo(CURRENT_HERO_URL)
        assertThat(decoratedHero.tags).anyMatch { it.startsWith("xp_fastly_1x1:") }
        with(decoratedHero.optimizedUrl!!) {
            assertThat(this).contains("precrop=")
            assertThat(this).contains("canvas=")
            assertThat(this).contains("bg-color=")
        }
    }

    @Test
    fun `applies the 1x1 FOCUS crop to a vertical product's hero only when the client renders it 1x1`() {
        enableFocus()
        val baseProduct = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL)
        val product = baseProduct.copy(visuals = baseProduct.visuals!!.copy(showVerticalImage = true))

        val squareResult = decorate(product, dynamoFocusOnlySuggestion(), servesVerticalImagery = false)
        val verticalResult = decorate(product, dynamoFocusOnlySuggestion(), servesVerticalImagery = true)

        val squareHero = squareResult.visuals!!.images.single()
        assertThat(squareResult.visuals!!.showVerticalImage).isTrue()
        assertThat(squareHero.tags).anyMatch { it.startsWith("xp_fastly_1x1:") }
        assertThat(squareHero.optimizedUrl).contains("precrop=776,776,x0,y0")
        assertThat(verticalResult.visuals!!.images.single()).isEqualTo(product.visuals!!.images.single())
    }

    @Test
    fun `leaves hero unchanged for Dynamo FOCUS-only crops when FOCUS is disabled`() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus()
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL)

        val result = decorate(product, dynamoFocusOnlySuggestion())

        assertThat(result.visuals!!.images.single()).isEqualTo(product.visuals!!.images.single())
    }

    @Test
    fun `early-returns visuals when suggestion has none of the five image fields`() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus()
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL)

        val result = decorate(
            product,
            ProductContentSuggestion(
                productToken = PRODUCT_TOKEN,
                title = ProductContentSuggestion.TitleSuggestion(
                    byModelVersion = mapOf(TitleRecommendation.ModelVersion.V3 to "Title only"),
                ),
            ),
        )

        assertThat(result.visuals!!.images.single()).isEqualTo(product.visuals!!.images.single())
    }

    @Test
    fun `early-returns visuals when focusCrops has no usable Fastly params`() {
        enableFocus()
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL)

        val result = decorate(
            product,
            ProductContentSuggestion(
                productToken = PRODUCT_TOKEN,
                focusCrops = FocusCropsSuggestion(
                    byImageToken = mapOf(
                        HERO_TOKEN.toToken<IMAGE>() to FocusCropByModelVersion(
                            byModelVersion = mapOf(ModelVersion.FOCUS_V3_WB_NON_APPAREL to FocusCrop()),
                        ),
                    ),
                ),
            ),
        )

        assertThat(result.visuals!!.images.single()).isEqualTo(product.visuals!!.images.single())
    }

    @Test
    fun `crops gallery and option photos when non-hero apply is enabled`() {
        enableFocus()
        every { settings.get(retailerSessionData, ENABLE_FOCUS_NON_HERO_APPLY_260928) } returns true
        val galleryImage = Image(token = GALLERY_TOKEN, url = GALLERY_URL, type = Image.Type.PRODUCT, sequence = 1L)
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = OPTION_URL).copy(
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_TOKEN, url = CURRENT_HERO_URL, type = Image.Type.HERO, sequence = 0L),
                    galleryImage,
                ),
                showVerticalImage = false,
            ),
        )

        val result = decorate(product, galleryAndOptionFocusSuggestion())

        val decoratedHero = result.visuals!!.images.first { it.type == Image.Type.HERO }
        val decoratedGallery = result.visuals!!.images.first { it.token == GALLERY_TOKEN }
        val decoratedOption = result.options.getValue(OPTION_TOKEN).images.single()
        assertThat(decoratedHero.optimizedUrl).contains("precrop=776,776,x0,y0")
        assertThat(decoratedGallery.optimizedUrl).contains("precrop=640,640,x20,y10")
        assertThat(decoratedOption.optimizedUrl).contains("precrop=500,500,x10,y10")
    }

    @Test
    fun `leaves gallery and option photos unchanged when non-hero apply is disabled`() {
        enableFocus()
        val galleryImage = Image(token = GALLERY_TOKEN, url = GALLERY_URL, type = Image.Type.PRODUCT, sequence = 1L)
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = OPTION_URL).copy(
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_TOKEN, url = CURRENT_HERO_URL, type = Image.Type.HERO, sequence = 0L),
                    galleryImage,
                ),
                showVerticalImage = false,
            ),
        )

        val result = decorate(product, galleryAndOptionFocusSuggestion())

        val decoratedHero = result.visuals!!.images.first { it.type == Image.Type.HERO }
        assertThat(decoratedHero.optimizedUrl).contains("precrop=776,776,x0,y0")
        assertThat(result.visuals!!.images.first { it.token == GALLERY_TOKEN }).isEqualTo(galleryImage)
        with(result.options.getValue(OPTION_TOKEN).images.single()) {
            assertThat(url).isEqualTo(OPTION_URL)
            assertThat(optimizedUrl).isNull()
        }
    }

    @Test
    fun `option copy of the hero takes the hero's FOCUS crop`() {
        enableFocus()
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL)

        val result = decorate(product, dynamoFocusOnlySuggestion())

        val decoratedHero = result.visuals!!.images.single()
        with(result.options.getValue(OPTION_TOKEN).images.single()) {
            assertThat(token).isEqualTo(product.options.getValue(OPTION_TOKEN).images.single().token)
            assertThat(tags).isEqualTo(decoratedHero.tags)
            assertThat(optimizedUrl).isEqualTo(decoratedHero.optimizedUrl)
            assertThat(optimizedUrl).contains("precrop=776,776,x0,y0")
        }
    }

    @Test
    fun `option copy of the hero takes the hero's crop when decoration leaves the hero unchanged`() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus()
        val hero = Image(
            token = HERO_TOKEN,
            url = CURRENT_HERO_URL,
            type = Image.Type.HERO,
            tags = listOf(AUTO_CROP_1X1_TAG),
            sequence = 0L,
        ).to1x1Image()
        val optionCopyOfHero = Image(
            token = "i_option",
            url = CURRENT_HERO_URL,
            tags = listOf(CLOUDINARY_CROP_FILL_TAG),
            sequence = 0L,
        ).to1x1Image()
        val product = productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = CURRENT_HERO_URL).copy(
            visuals = PdpProduct.Visuals(images = listOf(hero), showVerticalImage = false),
            options = mapOf(OPTION_TOKEN to ProductOption(token = OPTION_TOKEN, images = listOf(optionCopyOfHero))),
        )

        val result = decorate(product, dynamoFocusOnlySuggestion())

        assertThat(result.visuals!!.images.single()).isEqualTo(hero)
        with(result.options.getValue(OPTION_TOKEN).images.single()) {
            assertThat(token).isEqualTo(optionCopyOfHero.token)
            assertThat(tags).containsExactly(AUTO_CROP_1X1_TAG)
            assertThat(optimizedUrl).isEqualTo(hero.optimizedUrl)
        }
    }

    @Test
    fun `stacking crops only the HIS hero and leaves the demoted original hero uncropped`() {
        enableHisAndFocus(stackFocusOnHis = true)
        every { settings.get(retailerSessionData, ENABLE_FOCUS_NON_HERO_APPLY_260928) } returns true
        val product = productWithHisPhotoInGallery()

        val result = decorate(product, hisSuggestion(hisPhotoHasHeroCrop = true))

        val images = result.visuals!!.images
        with(images.single { it.type == Image.Type.HERO }) {
            assertThat(url).isEqualTo(HIS_URL)
            assertThat(optimizedUrl).contains("precrop=640,640,x20,y10")
        }
        assertThat(images.single { it.token == HERO_TOKEN })
            .isEqualTo(product.visuals!!.images.single { it.token == HERO_TOKEN }.copy(type = Image.Type.PRODUCT))
        assertThat(images.single { it.token == GALLERY_TOKEN })
            .isEqualTo(product.visuals!!.images.single { it.token == GALLERY_TOKEN })
        val optionImages = result.options.getValue(OPTION_TOKEN).images
        assertThat(optionImages.single { it.url == HIS_URL }.optimizedUrl).contains("precrop=640,640,x20,y10")
        assertThat(optionImages.single { it.url == CURRENT_HERO_URL })
            .isEqualTo(product.options.getValue(OPTION_TOKEN).images.single { it.url == CURRENT_HERO_URL })
    }

    @Test
    fun `with stacking on and HIS in control, the HIS photo's hero crop stays off its gallery and option copies`() {
        every { settings.get(retailerSessionData, ENABLE_FOCUS_NON_HERO_APPLY_260928) } returns true
        val product = productWithHisPhotoInGallery()
        enableHisAndFocus(stackFocusOnHis = false, enabledHisModelVersions = listOf())
        val stackingOff = decorate(product, hisSuggestion(hisPhotoHasHeroCrop = false))
        enableHisAndFocus(stackFocusOnHis = true, enabledHisModelVersions = listOf())

        val result = decorate(product, hisSuggestion(hisPhotoHasHeroCrop = true))

        assertThat(result).isEqualTo(stackingOff)
        val images = result.visuals!!.images
        with(images.single { it.type == Image.Type.HERO }) {
            assertThat(url).isEqualTo(CURRENT_HERO_URL)
            assertThat(optimizedUrl).contains("precrop=776,776,x0,y0")
        }
        assertThat(images.single { it.token == HIS_TOKEN })
            .isEqualTo(product.visuals!!.images.single { it.token == HIS_TOKEN })
        assertThat(result.options.getValue(OPTION_TOKEN).images.single { it.url == HIS_URL })
            .isEqualTo(product.options.getValue(OPTION_TOKEN).images.single { it.url == HIS_URL })
    }

    @Test
    fun `without stacking FOCUS on the original hero blocks HIS as today`() {
        enableHisAndFocus(stackFocusOnHis = false)
        every { settings.get(retailerSessionData, ENABLE_FOCUS_NON_HERO_APPLY_260928) } returns true
        val product = productWithHisPhotoInGallery()

        val result = decorate(product, hisSuggestion(hisPhotoHasHeroCrop = false))

        val images = result.visuals!!.images
        with(images.single { it.type == Image.Type.HERO }) {
            assertThat(url).isEqualTo(CURRENT_HERO_URL)
            assertThat(optimizedUrl).contains("precrop=776,776,x0,y0")
        }
        assertThat(images.filter { it.type != Image.Type.HERO })
            .containsExactlyElementsOf(product.visuals!!.images.filter { it.type != Image.Type.HERO })
        assertThat(result.options.getValue(OPTION_TOKEN).images.single { it.url == CURRENT_HERO_URL }.optimizedUrl)
            .contains("precrop=776,776,x0,y0")
    }

    private fun decorate(
        product: PdpProduct,
        suggestion: ProductContentSuggestion?,
        servesVerticalImagery: Boolean = product.visuals?.showVerticalImage == true,
        localeKey: LocaleKey = LocaleKey.ENGLISH,
    ): PdpProduct {
        return decorator.decorate(
            pdpProduct = product,
            applicableSuggestion = suggestion?.toApplicableForTest(),
            localeKey = localeKey,
            sessionData = retailerSessionData,
            requestId = REQUEST_ID,
            servesVerticalImagery = servesVerticalImagery,
        )
    }

    private fun enableMarkdownCandidateBoldStripping() {
        every { settings.get(ENABLE_UNICODE_BOLD_STRIPPING_FOR_MARKDOWN_DESCRIPTION_CANDIDATES_260824) } returns true
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus()
    }

    private fun productWithMarkdownCandidateDescription(): PdpProduct = PdpProduct(
        token = PRODUCT_TOKEN.id,
        details = Details(description = UserTranslatedString(translated = MARKDOWN_DISPLAY_TEXT)),
    )

    private fun markdownDescriptionSuggestion(): ProductContentSuggestion = ProductContentSuggestion(
        productToken = PRODUCT_TOKEN,
        markdownDescription = ProductContentSuggestion.ProductMarkdownDescription(
            markdownText = "**features**",
            originalPlaintextDescription = MARKDOWN_FINGERPRINT,
            localeKey = LocaleKey.ENGLISH,
            modelVersion = MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1,
        ),
    )

    private fun pincerSuggestionFrom(originalImageUrl: String): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            higherResReplacement = ProductContentSuggestion.HigherResReplacementSuggestion(
                originalImageUrl = originalImageUrl,
                replacementImageUrl = PINCER_URL,
            ),
        )
    }

    private fun colorLightingSuggestionFrom(originalImageUrl: String): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            higherResReplacement = ProductContentSuggestion.HigherResReplacementSuggestion(
                originalImageUrl = originalImageUrl,
                replacementImage = Image(
                    token = "i_color_lighting",
                    url = COLOR_LIGHTING_URL,
                    width = 2000,
                    height = 2000,
                ),
                modelVersion = HigherResReplacementRecommendation.ModelVersion.COLOR_LIGHTING_V1,
            ),
        )
    }

    private fun dynamoFocusOnlySuggestion(): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(
                    HERO_TOKEN.toToken<IMAGE>() to FocusCropByModelVersion(
                        byModelVersion = mapOf(
                            ModelVersion.FOCUS_V3_WB_NON_APPAREL to FocusCrop(
                                params1x1 = FastlyCropParams(
                                    preCrop = "776,776,x0,y0",
                                    canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                                    bgColor = "FFFFFF",
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        )
    }

    private fun galleryAndOptionFocusSuggestion(): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            focusCrops = FocusCropsSuggestion(
                byImageToken = mapOf(
                    HERO_TOKEN.toToken<IMAGE>() to cropByPreCrop("776,776,x0,y0"),
                    GALLERY_TOKEN.toToken<IMAGE>() to cropByPreCrop("640,640,x20,y10"),
                    "i_option".toToken<IMAGE>() to cropByPreCrop("500,500,x10,y10"),
                ),
            ),
        )
    }

    private fun cropByPreCrop(preCrop: String): FocusCropByModelVersion {
        return FocusCropByModelVersion(
            byModelVersion = mapOf(
                ModelVersion.FOCUS_V3_WB_NON_APPAREL to FocusCrop(
                    params1x1 = FastlyCropParams(
                        preCrop = preCrop,
                        canvas = "100.0p,100.0p,offset-x0.0p,offset-y0.0p",
                        bgColor = "FFFFFF",
                    ),
                ),
            ),
        )
    }

    private fun productWith(heroUrl: String, optionImageUrl: String): PdpProduct {
        return PdpProduct(
            token = PRODUCT_TOKEN.id,
            name = UserTranslatedString("Test Product"),
            visuals = PdpProduct.Visuals(
                images = listOf(Image(token = HERO_TOKEN, url = heroUrl, type = Image.Type.HERO, sequence = 0L)),
                showVerticalImage = false,
            ),
            options = mapOf(
                OPTION_TOKEN to ProductOption(
                    token = OPTION_TOKEN,
                    images = listOf(Image(token = "i_option", url = optionImageUrl, sequence = 0L)),
                ),
            ),
        )
    }

    private fun productWithGalleryImage(
        heroUrl: String,
        galleryImage: Image,
        showVerticalImage: Boolean = false,
    ): PdpProduct {
        val hero = Image(token = HERO_TOKEN, url = heroUrl, type = Image.Type.HERO, sequence = 0L)
        return productWith(heroUrl = heroUrl, optionImageUrl = OPTION_URL).copy(
            visuals = PdpProduct.Visuals(
                images = listOf(hero, galleryImage.copy(sequence = 1L)),
                showVerticalImage = showVerticalImage,
            ),
        )
    }

    private fun enableHisAndFocus(
        stackFocusOnHis: Boolean,
        enabledHisModelVersions: List<ModelVersion> = listOf(ModelVersion.HIS_BANDIT_V2),
    ) {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V3_WB_NON_APPAREL),
            enabledHisModelVersions = enabledHisModelVersions,
            stackFocusOnHis = stackFocusOnHis,
        )
    }

    private fun hisPhoto(): Image = Image(token = HIS_TOKEN, url = HIS_URL, type = Image.Type.PRODUCT, sequence = 1L)

    private fun productWithHisPhotoInGallery(): PdpProduct {
        return productWith(heroUrl = CURRENT_HERO_URL, optionImageUrl = OPTION_URL).copy(
            visuals = PdpProduct.Visuals(
                images = listOf(
                    Image(token = HERO_TOKEN, url = CURRENT_HERO_URL, type = Image.Type.HERO, sequence = 0L),
                    hisPhoto(),
                    Image(token = GALLERY_TOKEN, url = GALLERY_URL, type = Image.Type.PRODUCT, sequence = 2L),
                ),
                showVerticalImage = false,
            ),
            options = mapOf(
                OPTION_TOKEN to ProductOption(
                    token = OPTION_TOKEN,
                    images = listOf(
                        Image(token = HIS_TOKEN, url = HIS_URL, sequence = 0L),
                        Image(token = HERO_TOKEN, url = CURRENT_HERO_URL, sequence = 1L),
                    ),
                ),
            ),
        )
    }

    /** A HIS suggestion as the PDP producer filter leaves it: the HIS photo keeps its hero crop only when stacking. */
    private fun hisSuggestion(hisPhotoHasHeroCrop: Boolean): ProductContentSuggestion {
        return ProductContentSuggestion(
            productToken = PRODUCT_TOKEN,
            heroImage = ProductContentSuggestion.HeroImageSuggestion(
                image = hisPhoto(),
                hisModelVersion = ModelVersion.HIS_BANDIT_V2,
                focusModelVersion = null,
            ),
            focusCrops = FocusCropsSuggestion(
                byImageToken = buildMap {
                    put(HERO_TOKEN.toToken<IMAGE>(), cropByPreCrop("776,776,x0,y0"))
                    if (hisPhotoHasHeroCrop) {
                        put(HIS_TOKEN.toToken<IMAGE>(), cropByPreCrop("640,640,x20,y10"))
                    }
                },
            ),
        )
    }

    private fun enableColorLighting() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledHigherResReplacementModelVersions = listOf(
                HigherResReplacementRecommendation.ModelVersion.COLOR_LIGHTING_V1,
            ),
        )
    }

    private fun enablePincer() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledHigherResReplacementModelVersions = listOf(
                HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
            ),
        )
    }

    private fun enableDescription() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledDescriptionModelVersions = listOf(DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1),
        )
    }

    private fun enableFocus() {
        every { listingQualityProductExperimentation.getAllExperiments() } returns experimentationStatus(
            enabledFocusModelVersions = listOf(ModelVersion.FOCUS_V3_WB_NON_APPAREL),
        )
    }

    private fun experimentationStatus(
        enabledDescriptionModelVersions: List<DescriptionRecommendation.ModelVersion> = listOf(),
        enabledHigherResReplacementModelVersions: List<HigherResReplacementRecommendation.ModelVersion> = listOf(),
        enabledFocusModelVersions: List<ModelVersion> = listOf(),
        enabledMarkdownDescriptionModelVersions: List<MarkdownDescriptionRecommendation.ModelVersion> = listOf(),
        enabledEnrichedImagesModelVersions: List<EnrichedImagesRecommendation.ModelVersion> = listOf(),
        enabledHisModelVersions: List<ModelVersion> = listOf(),
        stackFocusOnHis: Boolean = false,
    ): ExperimentationStatus {
        return ExperimentationStatus(
            retailerToken = RETAILER_TOKEN,
            enabledHisModelVersions = enabledHisModelVersions,
            enabledFocusModelVersions = enabledFocusModelVersions,
            enabledDescriptionModelVersions = enabledDescriptionModelVersions,
            enabledHigherResReplacementModelVersions = enabledHigherResReplacementModelVersions,
            enabledMarkdownDescriptionModelVersions = enabledMarkdownDescriptionModelVersions,
            enabledEnrichedImagesModelVersions = enabledEnrichedImagesModelVersions,
            stackFocusOnHis = stackFocusOnHis,
        )
    }
}
