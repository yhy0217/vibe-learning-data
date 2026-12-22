package com.faire.product_listing_quality.suggestion

import com.faire.carts.persistence.DbImage
import com.faire.carts.persistence.DbListingQualityHeroImageSuggestion
import com.faire.carts.persistence.ListingQualityHeroImageSuggestionQueries
import com.faire.carts.persistence.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionType
import com.faire.proto.data.Image
import com.faire.proto.product_listing_quality.ProductListingQualityRecommendation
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
internal class CartsListingQualitySuggestionFetcherTest {
    @Nested
    @TagProductArea(ProductArea.PRODUCT_LISTING_QUALITY)
    internal inner class GetSuggestionsTest {
        private val transactor = mockk<Transactor>()
        private val session = mockk<ReadSession>(relaxed = true)
        private val dynamoSuggestionFetcher = mockk<DynamoDbListingQualitySuggestionFetcher>()

        private lateinit var fetcher: CartsListingQualitySuggestionFetcher
        private var replicaTransactionCount = 0

        private val productToken1 = Token.generate<PRODUCT>()
        private val productToken2 = Token.generate<PRODUCT>()
        private val modelVersion = ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V3

        @BeforeEach
        fun setUp() {
            fetcher = CartsListingQualitySuggestionFetcher(
                transactor = transactor,
                dynamoSuggestionFetcher = dynamoSuggestionFetcher,
            )

            mockkObject(ListingQualityHeroImageSuggestionQueries)
            mockkObject(ProductOptionQueries)

            replicaTransactionCount = 0
            every { transactor.callReplicaReadOnly<Any>(any()) } answers {
                replicaTransactionCount++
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
            val dbImage = mockk<DbImage>(relaxed = true)
            every { dbImage.toImage() } returns Image(url = "suggested-image.jpg")

            val dbSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { dbSuggestion.productToken } returns productToken1
            every { dbSuggestion.suggestedImage } returns dbImage
            every { dbSuggestion.type } returns ListingQualityHeroImageSuggestionType.SWAP
            every { dbSuggestion.modelVersion } returns modelVersion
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
            assertThat(suggestion?.heroImage?.hisModelVersion).isEqualTo(modelVersion)
            assertThat(suggestion?.heroImage?.focusModelVersion).isNull()
            assertThat(suggestion?.supplement?.optionCount).isEqualTo(2)
        }

        @Test
        fun `returns suggestions with CROP type hero images without option counts`() {
            val dbImage = mockk<DbImage>(relaxed = true)
            every { dbImage.toImage() } returns Image(url = "cropped-image.jpg")

            val dbSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { dbSuggestion.productToken } returns productToken1
            every { dbSuggestion.suggestedImage } returns dbImage
            every { dbSuggestion.type } returns ListingQualityHeroImageSuggestionType.CROP
            every { dbSuggestion.modelVersion } returns modelVersion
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
        fun `keep images and model versions when both types exist for same product`() {
            val swapImage = mockk<DbImage>(relaxed = true)
            every { swapImage.toImage() } returns Image(url = "swap-image.jpg")

            val cropImage = mockk<DbImage>(relaxed = true)
            every { cropImage.toImage() } returns Image(url = "crop-image.jpg")

            val swapSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { swapSuggestion.productToken } returns productToken1
            every { swapSuggestion.suggestedImage } returns swapImage
            every { swapSuggestion.type } returns ListingQualityHeroImageSuggestionType.SWAP
            every { swapSuggestion.modelVersion } returns modelVersion

            val cropSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { cropSuggestion.productToken } returns productToken1
            every { cropSuggestion.suggestedImage } returns cropImage
            every { cropSuggestion.type } returns ListingQualityHeroImageSuggestionType.CROP
            every { cropSuggestion.modelVersion } returns ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V2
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
            assertThat(suggestion?.heroImage?.focusModelVersion).isEqualTo(ProductListingQualityRecommendation.HeroImageRecommendation.ModelVersion.V2)
            assertThat(suggestion?.supplement?.optionCount).isEqualTo(3)
        }

        @Test
        fun `reads hero image suggestions and option counts in a single replica transaction`() {
            val dbImage = mockk<DbImage>(relaxed = true)
            every { dbImage.toImage() } returns Image(url = "suggested-image.jpg")

            val dbSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { dbSuggestion.productToken } returns productToken1
            every { dbSuggestion.suggestedImage } returns dbImage
            every { dbSuggestion.type } returns ListingQualityHeroImageSuggestionType.SWAP
            every { dbSuggestion.modelVersion } returns modelVersion
            every {
                ListingQualityHeroImageSuggestionQueries.getActiveSuggestionsByProductTokens(
                    session = session,
                    productTokens = listOf(productToken1),
                )
            } returns listOf(dbSuggestion)
            every {
                ProductOptionQueries.getProductOptionCountByProductToken(session, setOf(productToken1))
            } returns mapOf(productToken1 to 4L)

            val result = fetcher.getSuggestions(
                productTokens = listOf(productToken1),
                suggestionTypes = setOf(ContentSuggestionType.HeroImage),
            )

            assertThat(result[productToken1]?.heroImage?.image?.url).isEqualTo("suggested-image.jpg")
            assertThat(result[productToken1]?.supplement?.optionCount).isEqualTo(4)
            assertThat(replicaTransactionCount).isEqualTo(1)
        }

        @Test
        fun `returns suggestions for all products even when some have no suggestions`() {
            val dbImage = mockk<DbImage>(relaxed = true)
            every { dbImage.toImage() } returns Image(url = "suggested-image.jpg")

            val dbSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { dbSuggestion.productToken } returns productToken1
            every { dbSuggestion.suggestedImage } returns dbImage
            every { dbSuggestion.type } returns ListingQualityHeroImageSuggestionType.SWAP
            every { dbSuggestion.modelVersion } returns modelVersion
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
            val dbImage = mockk<DbImage>(relaxed = true)
            every { dbImage.toImage() } returns Image(url = "suggested-image.jpg")

            val dbSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { dbSuggestion.productToken } returns productToken1
            every { dbSuggestion.suggestedImage } returns dbImage
            every { dbSuggestion.type } returns ListingQualityHeroImageSuggestionType.SWAP
            every { dbSuggestion.modelVersion } returns modelVersion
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
        fun `handles null suggested image gracefully`() {
            val dbSuggestion = mockk<DbListingQualityHeroImageSuggestion>(relaxed = true)
            every { dbSuggestion.productToken } returns productToken1
            every { dbSuggestion.suggestedImage } returns null
            every { dbSuggestion.type } returns ListingQualityHeroImageSuggestionType.SWAP
            every { dbSuggestion.modelVersion } returns modelVersion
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
    }
}
