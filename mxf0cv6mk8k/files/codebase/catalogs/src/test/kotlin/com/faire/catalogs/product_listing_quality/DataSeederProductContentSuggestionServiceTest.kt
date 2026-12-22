package com.faire.catalogs.product_listing_quality

import com.faire.api.isBadRequest
import com.faire.catalogs.product_listing_quality.service.DataSeederProductContentSuggestionService
import com.faire.catalogs.product_listing_quality.service.SeedPdpSectionsSuggestionConverter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.env.ConfigVars
import com.faire.core.gson.GsonModule
import com.faire.core.gson.adapters.KotlinDataClassReflectionBasedTypeAdapterFactory
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.LocaleKey
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionV2
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionV2DynamoBackedDataProvider
import com.faire.product_listing_quality.suggestion.ProductContentSuggestionV2Parser
import com.faire.product_listing_quality.suggestion.toV2
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.EnrichedImagesRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.HigherResReplacementRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.MarkdownDescriptionRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import com.faire.proto.product_listing_quality.SeedProductContentSuggestion
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionEnrichedImages
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionHigherResReplacement
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionMarkdownDescription
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionOutpaintedReplacement
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSections
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionPdpSectionsSection
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionTitle
import com.faire.proto.product_listing_quality.SeedProductContentSuggestionsRequest
import com.google.gson.Gson
import com.google.inject.Guice
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.localization.proto.LocaleKey as LocaleKeyProto

private const val ORIGINAL_IMAGE_URL = "https://cdn.faire.com/original-hero"
private const val REPLACEMENT_IMAGE_URL = "https://cdn.faire.com/replacement"
private const val MARKDOWN_TEXT = "**Bold** copy"
private const val ORIGINAL_PLAINTEXT_DESCRIPTION = "Bold copy"
private const val SUGGESTED_TITLE = "Clean formatted title"
private const val PDP_SECTION_TITLE = "Details"

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class DataSeederProductContentSuggestionServiceTest {
    private val gson: Gson = Guice.createInjector(
        GsonAdaptersModule,
        { it.bind(ConfigVars::class.java).toInstance(mockk<ConfigVars>(relaxed = true)) },
    ).getInstance(Gson::class.java)
    private val parser = ProductContentSuggestionV2Parser.create(gson)
    private val v2Suggestions = mockk<ProductContentSuggestionV2DynamoBackedDataProvider>(relaxed = true)
    private val writtenV2Items = mutableListOf<Pair<Token<PRODUCT>, String>>()
    private val service = DataSeederProductContentSuggestionService(
        v2Suggestions = v2Suggestions,
        gson = gson,
    )
    private val productToken = Token.generate<PRODUCT>()

    @BeforeEach
    fun setUp() {
        writtenV2Items.clear()
        every { v2Suggestions.putItem(any(), any()) } answers {
            writtenV2Items.add(firstArg<Token<PRODUCT>>() to secondArg())
        }
    }

    @Test
    fun `writes pincer and pie suggestions to Dynamo`() {
        val replacementImage = Image(url = REPLACEMENT_IMAGE_URL)
        val enrichedImage = Image(url = "https://cdn.faire.com/enriched")

        val response = service.seedContentSuggestions(
            SeedProductContentSuggestionsRequest(
                suggestions = listOf(
                    SeedProductContentSuggestion(
                        productToken = productToken.id,
                        higherResReplacement = SeedProductContentSuggestionHigherResReplacement(
                            originalImageUrl = ORIGINAL_IMAGE_URL,
                            replacementImageUrl = REPLACEMENT_IMAGE_URL,
                            replacementImage = replacementImage,
                        ),
                        enrichedImages = SeedProductContentSuggestionEnrichedImages(
                            images = listOf(enrichedImage),
                            modelVersion = EnrichedImagesRecommendation.ModelVersion.PIE_V2,
                        ),
                    ),
                ),
            ),
        )

        assertThat(response.seededCount).isEqualTo(1)
        assertThat(writtenV2()).containsExactly(
            ProductContentSuggestion(
                productToken = productToken,
                higherResReplacement = ProductContentSuggestion.HigherResReplacementSuggestion(
                    originalImageUrl = ORIGINAL_IMAGE_URL,
                    replacementImageUrl = REPLACEMENT_IMAGE_URL,
                    replacementImage = replacementImage,
                    modelVersion = HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
                ),
                enrichedImages = ProductContentSuggestion.EnrichedImagesSuggestion(
                    images = listOf(enrichedImage),
                    modelVersion = EnrichedImagesRecommendation.ModelVersion.PIE_V2,
                ),
            ).toV2(),
        )
        assertThat(writtenV2().single().imageReplacement!!.byModelVersion.keys).containsExactly("PINCER_V1")
    }

    @Test
    fun `replaces the row with only requested suggestion types`() {
        service.seedContentSuggestions(validHigherResRequest())

        with(writtenV2().single()) {
            assertThat(imageReplacement).isNotNull()
            assertThat(imageEnrichment).isNull()
            assertThat(titleReplacement).isNull()
            assertThat(descriptionReplacement).isNull()
            assertThat(focusCrops).isNull()
            assertThat(pdpSections).isNull()
        }
    }

    @Test
    fun `writes a Pincer replacement and V4 title to the v2 table`() {
        val response = service.seedContentSuggestions(
            SeedProductContentSuggestionsRequest(
                suggestions = listOf(
                    SeedProductContentSuggestion(
                        productToken = productToken.id,
                        higherResReplacement = SeedProductContentSuggestionHigherResReplacement(
                            originalImageUrl = ORIGINAL_IMAGE_URL,
                            replacementImageUrl = REPLACEMENT_IMAGE_URL,
                            modelVersion = HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
                        ),
                        title = SeedProductContentSuggestionTitle(
                            suggestedTitle = SUGGESTED_TITLE,
                            modelVersion = TitleRecommendation.ModelVersion.V4,
                        ),
                    ),
                ),
            ),
        )

        val expected = ProductContentSuggestion(
            productToken = productToken,
            higherResReplacement = ProductContentSuggestion.HigherResReplacementSuggestion(
                originalImageUrl = ORIGINAL_IMAGE_URL,
                replacementImageUrl = REPLACEMENT_IMAGE_URL,
                modelVersion = HigherResReplacementRecommendation.ModelVersion.PINCER_V1,
            ),
            title = ProductContentSuggestion.TitleSuggestion(
                byModelVersion = mapOf(TitleRecommendation.ModelVersion.V4 to SUGGESTED_TITLE),
            ),
        )
        assertThat(response.seededCount).isEqualTo(1)
        assertThat(writtenV2Items.single().first).isEqualTo(productToken)
        assertThat(writtenV2()).containsExactly(expected.toV2())
    }

    @Test
    fun `writes title suggestions to Dynamo`() {
        val response = service.seedContentSuggestions(
            validTitleRequest(modelVersion = TitleRecommendation.ModelVersion.V2),
        )

        assertThat(response.seededCount).isEqualTo(1)
        assertThat(writtenV2()).containsExactly(
            ProductContentSuggestion(
                productToken = productToken,
                title = ProductContentSuggestion.TitleSuggestion(
                    byModelVersion = mapOf(TitleRecommendation.ModelVersion.V2 to SUGGESTED_TITLE),
                ),
            ).toV2(),
        )
    }

    @Test
    fun `writes markdown description suggestions to Dynamo`() {
        val response = service.seedContentSuggestions(
            validMarkdownRequest(
                modelVersion = MarkdownDescriptionRecommendation.ModelVersion.DESCRIPTION_FORMAT_V2,
            ),
        )

        assertThat(response.seededCount).isEqualTo(1)
        assertThat(writtenV2()).containsExactly(
            ProductContentSuggestion(
                productToken = productToken,
                markdownDescription = ProductContentSuggestion.ProductMarkdownDescription(
                    markdownText = MARKDOWN_TEXT,
                    originalPlaintextDescription = ORIGINAL_PLAINTEXT_DESCRIPTION,
                    localeKey = LocaleKey.ENGLISH,
                    modelVersion = MarkdownDescriptionRecommendation.ModelVersion.DESCRIPTION_FORMAT_V2,
                ),
            ).toV2(),
        )
    }

    @Test
    fun `writes pdp sections suggestions to Dynamo`() {
        val pdpSections = SeedProductContentSuggestionPdpSections(
            sections = listOf(SeedProductContentSuggestionPdpSectionsSection(title = PDP_SECTION_TITLE)),
        )

        service.seedContentSuggestions(
            SeedProductContentSuggestionsRequest(
                suggestions = listOf(
                    SeedProductContentSuggestion(productToken = productToken.id, pdpSections = pdpSections),
                ),
            ),
        )

        assertThat(writtenV2()).containsExactly(
            ProductContentSuggestion(
                productToken = productToken,
                pdpSections = SeedPdpSectionsSuggestionConverter.toPdpSectionsSuggestion(pdpSections),
            ).toV2(),
        )
    }

    @Test
    fun `defaults all model versions`() {
        service.seedContentSuggestions(
            SeedProductContentSuggestionsRequest(
                suggestions = listOf(
                    SeedProductContentSuggestion(
                        productToken = productToken.id,
                        higherResReplacement = SeedProductContentSuggestionHigherResReplacement(
                            originalImageUrl = ORIGINAL_IMAGE_URL,
                            replacementImageUrl = REPLACEMENT_IMAGE_URL,
                        ),
                        enrichedImages = SeedProductContentSuggestionEnrichedImages(
                            images = listOf(Image(url = REPLACEMENT_IMAGE_URL)),
                        ),
                        markdownDescription = SeedProductContentSuggestionMarkdownDescription(
                            markdownText = MARKDOWN_TEXT,
                            originalPlaintextDescription = ORIGINAL_PLAINTEXT_DESCRIPTION,
                            localeKey = LocaleKey.ENGLISH.toProto(),
                        ),
                        title = SeedProductContentSuggestionTitle(
                            suggestedTitle = SUGGESTED_TITLE,
                        ),
                    ),
                ),
            ),
        )

        with(writtenV2().single()) {
            assertThat(imageReplacement!!.byModelVersion.keys)
                .containsExactly(HigherResReplacementRecommendation.ModelVersion.PINCER_V1.name)
            assertThat(imageEnrichment!!.byModelVersion.keys)
                .containsExactly(EnrichedImagesRecommendation.ModelVersion.PIE_V1.name)
            assertThat(descriptionReplacement!!.byModelVersion.keys)
                .containsExactly(MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1.name)
            assertThat(titleReplacement!!.byModelVersion)
                .isEqualTo(mapOf(TitleRecommendation.ModelVersion.V4.name to SUGGESTED_TITLE))
        }
    }

    @Test
    fun `rejects an empty request`() {
        assertThatThrownBy {
            service.seedContentSuggestions(SeedProductContentSuggestionsRequest())
        }.isBadRequest("suggestions must not be empty")
    }

    @Test
    fun `rejects a missing product token`() {
        assertThatThrownBy {
            service.seedContentSuggestions(
                SeedProductContentSuggestionsRequest(
                    suggestions = listOf(
                        SeedProductContentSuggestion(
                            higherResReplacement = SeedProductContentSuggestionHigherResReplacement(
                                originalImageUrl = ORIGINAL_IMAGE_URL,
                                replacementImageUrl = REPLACEMENT_IMAGE_URL,
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest("productToken is required")
    }

    @Test
    fun `rejects an invalid product`() {
        assertThatThrownBy {
            service.seedContentSuggestions(
                validHigherResRequest(productToken = Token.generate<BRAND>().id),
            )
        }.isBadRequest("productToken must be a valid product token")
    }

    @Test
    fun `rejects a product without suggestions`() {
        assertThatThrownBy {
            service.seedContentSuggestions(
                SeedProductContentSuggestionsRequest(
                    suggestions = listOf(
                        SeedProductContentSuggestion(productToken = productToken.id),
                    ),
                ),
            )
        }.isBadRequest(
            "at least one of higherResReplacement, enrichedImages, " +
                "markdownDescription, title, or pdpSections is required for product ${productToken.id}",
        )
        assertThat(writtenV2Items).isEmpty()
    }

    @Test
    fun `rejects incomplete pincer suggestions`() {
        assertThatThrownBy {
            service.seedContentSuggestions(
                validHigherResRequest(originalImageUrl = null),
            )
        }.isBadRequest("originalImageUrl is required for higherResReplacement on product ${productToken.id}")

        assertThatThrownBy {
            service.seedContentSuggestions(
                validHigherResRequest(replacementImageUrl = null),
            )
        }.isBadRequest("replacementImageUrl is required for higherResReplacement on product ${productToken.id}")
    }

    @Test
    fun `rejects outpainted replacement suggestions`() {
        assertThatThrownBy {
            service.seedContentSuggestions(
                SeedProductContentSuggestionsRequest(
                    suggestions = listOf(
                        SeedProductContentSuggestion(
                            productToken = productToken.id,
                            outpaintedReplacement = SeedProductContentSuggestionOutpaintedReplacement(
                                originalImageUrl = ORIGINAL_IMAGE_URL,
                                replacementImage = Image(url = REPLACEMENT_IMAGE_URL),
                            ),
                        ),
                    ),
                ),
            )
        }.isBadRequest("outpaintedReplacement is no longer supported on product ${productToken.id}")
    }

    @Test
    fun `rejects incomplete markdown description suggestions`() {
        assertThatThrownBy {
            service.seedContentSuggestions(validMarkdownRequest(markdownText = null))
        }.isBadRequest("markdownText is required for markdownDescription on product ${productToken.id}")

        assertThatThrownBy {
            service.seedContentSuggestions(validMarkdownRequest(originalPlaintextDescription = null))
        }.isBadRequest(
            "originalPlaintextDescription is required for markdownDescription on product ${productToken.id}",
        )

        assertThatThrownBy {
            service.seedContentSuggestions(validMarkdownRequest(localeKey = null))
        }.isBadRequest("localeKey is required for markdownDescription on product ${productToken.id}")

        assertThatThrownBy {
            service.seedContentSuggestions(validMarkdownRequest(localeKey = LocaleKeyProto()))
        }.isBadRequest("localeKey.language is required for markdownDescription on product ${productToken.id}")
    }

    @Test
    fun `rejects incomplete title suggestions`() {
        assertThatThrownBy {
            service.seedContentSuggestions(validTitleRequest(suggestedTitle = null))
        }.isBadRequest("suggestedTitle is required for title on product ${productToken.id}")
    }

    @Test
    fun `rejects PIE suggestions without images`() {
        assertThatThrownBy {
            service.seedContentSuggestions(
                SeedProductContentSuggestionsRequest(
                    suggestions = listOf(
                        SeedProductContentSuggestion(
                            productToken = productToken.id,
                            enrichedImages = SeedProductContentSuggestionEnrichedImages(),
                        ),
                    ),
                ),
            )
        }.isBadRequest("images must not be empty for enrichedImages on product ${productToken.id}")
    }

    private fun writtenV2(): List<ProductContentSuggestionV2> =
        writtenV2Items.map { (_, json) -> parser.parse(json)!! }

    private fun validHigherResRequest(
        productToken: String = this.productToken.id,
        originalImageUrl: String? = ORIGINAL_IMAGE_URL,
        replacementImageUrl: String? = REPLACEMENT_IMAGE_URL,
    ): SeedProductContentSuggestionsRequest =
        SeedProductContentSuggestionsRequest(
            suggestions = listOf(
                SeedProductContentSuggestion(
                    productToken = productToken,
                    higherResReplacement = SeedProductContentSuggestionHigherResReplacement(
                        originalImageUrl = originalImageUrl,
                        replacementImageUrl = replacementImageUrl,
                    ),
                ),
            ),
        )

    private fun validMarkdownRequest(
        markdownText: String? = MARKDOWN_TEXT,
        originalPlaintextDescription: String? = ORIGINAL_PLAINTEXT_DESCRIPTION,
        localeKey: LocaleKeyProto? = LocaleKey.ENGLISH.toProto(),
        modelVersion: MarkdownDescriptionRecommendation.ModelVersion? = null,
    ): SeedProductContentSuggestionsRequest =
        SeedProductContentSuggestionsRequest(
            suggestions = listOf(
                SeedProductContentSuggestion(
                    productToken = productToken.id,
                    markdownDescription = SeedProductContentSuggestionMarkdownDescription(
                        markdownText = markdownText,
                        originalPlaintextDescription = originalPlaintextDescription,
                        localeKey = localeKey,
                        modelVersion = modelVersion,
                    ),
                ),
            ),
        )

    private fun validTitleRequest(
        suggestedTitle: String? = SUGGESTED_TITLE,
        modelVersion: TitleRecommendation.ModelVersion? = null,
    ): SeedProductContentSuggestionsRequest =
        SeedProductContentSuggestionsRequest(
            suggestions = listOf(
                SeedProductContentSuggestion(
                    productToken = productToken.id,
                    title = SeedProductContentSuggestionTitle(
                        suggestedTitle = suggestedTitle,
                        modelVersion = modelVersion,
                    ),
                ),
            ),
        )

    private object GsonAdaptersModule : KAbstractModule() {
        override fun configure() {
            install(object : GsonModule() {
                override fun configureGson() {
                    addTypeAdapterFactory<KotlinDataClassReflectionBasedTypeAdapterFactory>()
                }
            })
        }
    }
}
