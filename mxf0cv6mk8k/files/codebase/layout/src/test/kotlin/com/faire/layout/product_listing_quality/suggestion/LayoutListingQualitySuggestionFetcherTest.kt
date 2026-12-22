package com.faire.layout.product_listing_quality.suggestion

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbLayoutImage
import com.faire.layout.persistence.DbLayoutListingQualityHeroImageSuggestion
import com.faire.layout.persistence.ListingQualityHeroImageSuggestionQueries
import com.faire.layout.persistence.ListingQualityRecommendationQueries
import com.faire.layout.persistence.ProductOptionQueries
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.product_listing_quality.suggestion.ContentSuggestionType
import com.faire.product_listing_quality.suggestion.DynamoDbListingQualitySuggestionFetcher
import com.faire.product_listing_quality.suggestion.ProductContentSuggestion
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.MarkdownDescriptionRecommendation
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation.TitleRecommendation
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
internal class LayoutListingQualitySuggestionFetcherTest {
    @Nested
    @TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
    internal inner class GetSuggestionsTest {
        private val transactor = mockk<Transactor>()
        private val session = mockk<ReadSession>(relaxed = true)
        private val dynamoSuggestionFetcher = mockk<DynamoDbListingQualitySuggestionFetcher>()

        private lateinit var fetcher: LayoutListingQualitySuggestionFetcher
        private var replicaReadCount = 0

        private val productToken1 = Token.generate<PRODUCT>()
        private val productToken2 = Token.generate<PRODUCT>()
        private val modelVersion = ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V3

        @BeforeEach
        fun setUp() {
            fetcher = LayoutListingQualitySuggestionFetcher(
                transactor = transactor,
                dynamoSuggestionFetcher = dynamoSuggestionFetcher,
            )

            mockkObject(ListingQualityHeroImageSuggestionQueries)
            mockkObject(ListingQualityRecommendationQueries)
            mockkObject(ProductOptionQueries)

            every { transactor.callReplicaReadOnly<Any>(any()) } answers {
                replicaReadCount++
                val block = firstArg<(ReadSession) -> Any>()
                block(session)
            }
            // Default: Dynamo merger passes the existing DB suggestions through unchanged so the
            // existing image-only assertions keep working. Individual tests override when needed.
            every {
                dynamoSuggestionFetcher.getAndMergeSuggestions(any(), any(), any())
            } answers { thirdArg() }
        }

        @AfterEach
        fun tearDown() {
            unmockkObject(ListingQualityHeroImageSuggestionQueries)
            unmockkObject(ListingQualityRecommendationQueries)
            unmockkObject(ProductOptionQueries)
        }

        @Test
        fun `returns empty map when HeroImage is not in suggestionTypes`() {
            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(),
            )
            assertThat(result).isEmpty()
        }

        @Test
        fun `returns empty map when no suggestions are found`() {
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf()

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )
            assertThat(result).isEmpty()
        }

        @Test
        fun `returns suggestions with SWAP type hero images and option counts`() {
            val dbImage = mockk<DbLayoutImage>(relaxed = true)
            every { dbImage.toWire() } returns Image(url = "suggested-image.jpg")

            val dbSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = dbImage,
                type = ListingQualityHeroImageSuggestionType.SWAP,
                modelVersion = modelVersion,
            )
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf(dbSuggestion)
            every {
                ProductOptionQueries.getProductOptionCountByProductToken(session, setOf(productToken1))
            } returns mapOf(productToken1 to 2L)

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )

            assertThat(result).hasSize(1)
            val suggestion = result[productToken1]
            assertThat(suggestion).isNotNull()
            assertThat(suggestion?.heroImage).isNotNull()
            assertThat(suggestion?.heroImage?.image?.url).isEqualTo("suggested-image.jpg")
            assertThat(suggestion?.heroImage?.focusImage).isNull()
            assertThat(suggestion?.heroImage?.hisModelVersion).isEqualTo(modelVersion)
            assertThat(suggestion?.heroImage?.focusModelVersion).isNull()
            assertThat(suggestion?.supplement?.optionCount).isEqualTo(2)
        }

        @Test
        fun `returns suggestions with CROP type hero images without option counts`() {
            val dbImage = mockk<DbLayoutImage>(relaxed = true)
            every { dbImage.toWire() } returns Image(url = "cropped-image.jpg")

            val dbSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = dbImage,
                type = ListingQualityHeroImageSuggestionType.CROP,
                modelVersion = modelVersion,
            )
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf(dbSuggestion)

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )

            assertThat(result).hasSize(1)
            val suggestion = result[productToken1]
            assertThat(suggestion).isNotNull()
            assertThat(suggestion?.heroImage).isNotNull()
            assertThat(suggestion?.heroImage?.image).isNull()
            assertThat(suggestion?.heroImage?.focusImage?.url).isEqualTo("cropped-image.jpg")
            assertThat(suggestion?.heroImage?.hisModelVersion).isNull()
            assertThat(suggestion?.heroImage?.focusModelVersion).isEqualTo(modelVersion)
            assertThat(suggestion?.supplement?.optionCount).isNull()
        }

        @Test
        fun `prefers SWAP over CROP when both types exist for same product`() {
            val swapImage = mockk<DbLayoutImage>(relaxed = true)
            every { swapImage.toWire() } returns Image(url = "swap-image.jpg")

            val cropImage = mockk<DbLayoutImage>(relaxed = true)
            every { cropImage.toWire() } returns Image(url = "crop-image.jpg")

            val swapSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = swapImage,
                type = ListingQualityHeroImageSuggestionType.SWAP,
                modelVersion = modelVersion,
            )

            val cropSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = cropImage,
                type = ListingQualityHeroImageSuggestionType.CROP,
                modelVersion = ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.FOCUS_V2,
            )
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf(swapSuggestion, cropSuggestion)
            every {
                ProductOptionQueries.getProductOptionCountByProductToken(session, setOf(productToken1))
            } returns mapOf(productToken1 to 3L)

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )

            assertThat(result).hasSize(1)
            val suggestion = result[productToken1]
            assertThat(suggestion).isNotNull()
            assertThat(suggestion?.heroImage?.image?.url).isEqualTo("swap-image.jpg")
            assertThat(suggestion?.heroImage?.focusImage?.url).isEqualTo("crop-image.jpg")
            assertThat(suggestion?.heroImage?.hisModelVersion).isEqualTo(modelVersion)
            assertThat(suggestion?.heroImage?.focusModelVersion).isEqualTo(ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.FOCUS_V2)
            assertThat(suggestion?.supplement?.optionCount).isEqualTo(3)
        }

        @Test
        fun `returns suggestions for all products even when some have no suggestions`() {
            val dbImage = mockk<DbLayoutImage>(relaxed = true)
            every { dbImage.toWire() } returns Image(url = "suggested-image.jpg")

            val dbSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = dbImage,
                type = ListingQualityHeroImageSuggestionType.SWAP,
                modelVersion = modelVersion,
            )
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1, productToken2),
                )
            } returns listOf(dbSuggestion)
            every {
                ProductOptionQueries.getProductOptionCountByProductToken(session, setOf(productToken1))
            } returns mapOf(productToken1 to 1L)

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1, productToken2),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )

            assertThat(result).hasSize(2)
            val suggestion1 = result[productToken1]
            val suggestion2 = result[productToken2]
            assertThat(suggestion1?.heroImage).isNotNull()
            assertThat(suggestion1?.supplement?.optionCount).isEqualTo(1)
            assertThat(suggestion2?.heroImage).isNull()
            assertThat(suggestion2?.supplement?.optionCount).isNull()
        }

        @Test
        fun `merges Dynamo-sourced title suggestions on top of DB hero image suggestions`() {
            val dbImage = mockk<DbLayoutImage>(relaxed = true)
            every { dbImage.toWire() } returns Image(url = "suggested-image.jpg")
            val dbSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = dbImage,
                type = ListingQualityHeroImageSuggestionType.SWAP,
                modelVersion = modelVersion,
            )
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf(dbSuggestion)
            every {
                ProductOptionQueries.getProductOptionCountByProductToken(session, setOf(productToken1))
            } returns mapOf(productToken1 to 1L)

            val dynamoMerged = mapOf(
                productToken1 to ProductContentSuggestion(
                    productToken = productToken1,
                    heroImage = ProductContentSuggestion.HeroImageSuggestion(
                        image = Image(url = "suggested-image.jpg"),
                        hisModelVersion = modelVersion,
                        focusModelVersion = null,
                    ),
                    title = ProductContentSuggestion.TitleSuggestion(
                        byModelVersion = mapOf(TitleRecommendation.ModelVersion.V3 to "From Dynamo"),
                    ),
                ),
            )
            every {
                dynamoSuggestionFetcher.getAndMergeSuggestions(
                    productTokens = listOf(productToken1),
                    suggestionTypes = setOf(ContentSuggestionType.HeroImage, ContentSuggestionType.Title),
                    existingSuggestions = any(),
                )
            } returns dynamoMerged

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage, ContentSuggestionType.Title),
            )

            assertThat(result).hasSize(1)
            val suggestion = result[productToken1]
            assertThat(suggestion?.heroImage?.image?.url).isEqualTo("suggested-image.jpg")
            assertThat(suggestion?.title?.byModelVersion)
                .containsEntry(TitleRecommendation.ModelVersion.V3, "From Dynamo")
        }

        @Test
        fun `merges Dynamo-sourced markdown description when MarkdownDescription is requested`() {
            val dynamoMerged = mapOf(
                productToken1 to ProductContentSuggestion(
                    productToken = productToken1,
                    markdownDescription = expectedMarkdownDescription(),
                ),
            )
            every {
                dynamoSuggestionFetcher.getAndMergeSuggestions(
                    productTokens = listOf(productToken1),
                    suggestionTypes = setOf(ContentSuggestionType.MarkdownDescription),
                    existingSuggestions = mapOf(),
                )
            } returns dynamoMerged

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.MarkdownDescription),
            )

            assertThat(result).isEqualTo(dynamoMerged)
        }

        @Test
        fun `overlays Dynamo-sourced markdown description onto DB description when All is requested`() {
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf()
            every {
                ListingQualityRecommendationQueries.findDescriptionFormattingRecommendationsByProductTokens(
                    session = session,
                    productTokens = setOf(productToken1),
                )
            } returns mapOf(productToken1 to "A better description")

            val dynamoMerged = mapOf(
                productToken1 to ProductContentSuggestion(
                    productToken = productToken1,
                    description = ProductContentSuggestion.ProductDescription(
                        text = "A better description",
                        modelVersion = ProductListingQualityRecommendation.DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1,
                    ),
                    markdownDescription = expectedMarkdownDescription(),
                ),
            )
            every {
                dynamoSuggestionFetcher.getAndMergeSuggestions(
                    productTokens = listOf(productToken1),
                    suggestionTypes = ContentSuggestionType.All,
                    existingSuggestions = any(),
                )
            } returns dynamoMerged

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = ContentSuggestionType.All,
            )

            with(result.getValue(productToken1)) {
                assertThat(description?.text).isEqualTo("A better description")
                assertThat(markdownDescription).isEqualTo(expectedMarkdownDescription())
            }
        }

        @Test
        fun `handles null suggested image gracefully`() {
            val dbSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = null,
                type = ListingQualityHeroImageSuggestionType.SWAP,
                modelVersion = modelVersion,
            )
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf(dbSuggestion)

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )

            assertThat(result).isEmpty()
        }

        @Test
        fun `returns description suggestions when Description is in suggestionTypes`() {
            every {
                ListingQualityRecommendationQueries.findDescriptionFormattingRecommendationsByProductTokens(
                    session = session,
                    productTokens = setOf(productToken1),
                )
            } returns mapOf(productToken1 to "A better description")

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.Description),
            )

            assertThat(result).hasSize(1)
            val suggestion = result[productToken1]
            assertThat(suggestion).isNotNull()
            with(suggestion!!) {
                assertThat(heroImage).isNull()
                assertThat(description?.text).isEqualTo("A better description")
                assertThat(description?.modelVersion).isEqualTo(
                    ProductListingQualityRecommendation.DescriptionRecommendation.ModelVersion.DESCRIPTION_FORMATTING_V1,
                )
            }
        }

        @Test
        fun `returns both hero image and description suggestions from a single replica read when both types requested`() {
            val dbImage = mockk<DbLayoutImage>(relaxed = true)
            every { dbImage.toWire() } returns Image(url = "suggested-image.jpg")
            val dbSuggestion = dbSuggestionMock(
                session = session,
                productToken = productToken1,
                suggestedImage = dbImage,
                type = ListingQualityHeroImageSuggestionType.SWAP,
                modelVersion = modelVersion,
            )
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf(dbSuggestion)
            every {
                ProductOptionQueries.getProductOptionCountByProductToken(session, setOf(productToken1))
            } returns mapOf(productToken1 to 1L)
            every {
                ListingQualityRecommendationQueries.findDescriptionFormattingRecommendationsByProductTokens(
                    session = session,
                    productTokens = setOf(productToken1),
                )
            } returns mapOf(productToken1 to "A better description")

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage, ContentSuggestionType.Description),
            )

            assertThat(result).hasSize(1)
            val suggestion = result[productToken1]
            assertThat(suggestion?.heroImage?.image?.url).isEqualTo("suggested-image.jpg")
            assertThat(suggestion?.description?.text).isEqualTo("A better description")
            assertThat(suggestion?.supplement?.optionCount).isEqualTo(1)
            assertThat(replicaReadCount).isEqualTo(1)
        }

        @Test
        fun `returns empty map when Description requested but none found`() {
            every {
                ListingQualityRecommendationQueries.findDescriptionFormattingRecommendationsByProductTokens(
                    session = session,
                    productTokens = setOf(productToken1),
                )
            } returns mapOf()

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.Description),
            )

            assertThat(result).isEmpty()
        }

        private fun dbSuggestionMock(
            session: ReadSession,
            productToken: Token<PRODUCT>,
            suggestedImage: DbLayoutImage?,
            type: ListingQualityHeroImageSuggestionType,
            modelVersion: ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion,
        ): DbLayoutListingQualityHeroImageSuggestion {
            check(session === this@GetSuggestionsTest.session) {
                "test mock is bound to the enclosing class's session"
            }
            return mockk<DbLayoutListingQualityHeroImageSuggestion>(relaxed = true) {
                every { this@mockk.productToken } returns productToken
                every { this@mockk.suggestedImage } returns suggestedImage
                every { this@mockk.type } returns type
                every { this@mockk.modelVersion } returns modelVersion
            }
        }

        private fun expectedMarkdownDescription(): ProductContentSuggestion.ProductMarkdownDescription =
            ProductContentSuggestion.ProductMarkdownDescription(
                markdownText = "**Bold** copy",
                originalPlaintextDescription = "Bold copy",
                localeKey = LocaleKey.ENGLISH,
                modelVersion = MarkdownDescriptionRecommendation.ModelVersion.MARKDOWN_DESCRIPTION_V1,
            )
    }
}
