package com.faire.shop_integration.faire.brand.catalog

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.IMAGE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.CreateImageRequest
import com.faire.retailers.internal_service.CreateImageResponse
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.catalog.FaireProductImagePusher.ImageDataForImport
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource

private const val SHARED_EXTERNAL_ID = "shared-image"
private const val OTHER_EXTERNAL_ID = "other-image"
private const val PRODUCT_IMAGE_URL = "https://cdn.example.com/product.jpg"
private const val OPTION_IMAGE_URL = "https://cdn.example.com/option.jpg"
private const val OTHER_IMAGE_URL = "https://cdn.example.com/other.jpg"
private const val IDEMPOTENCE_TOKEN_PREFIX = "import-token"

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class FaireProductImagePusherTest {
    private val brandToken = Token.generate<BRAND>()
    private val brandLinkScoping = mockk<BrandLinkScoping> {
        every { faireBrandToken } returns brandToken
    }
    private val createImageRequests = mutableListOf<CreateImageRequest>()
    private val failUrls = mutableMapOf<String, CreateImageResponse.FailureType>()
    private val imageClient = mockk<BrandFaireInternalClient> {
        every { createImage(any()) } answers {
            val request = firstArg<CreateImageRequest>()
            createImageRequests.add(request)
            val failureType = failUrls[request.imageUrl]
            if (failureType != null) {
                CreateImageResponse(
                    success = false,
                    failureType = failureType,
                    failureMessage = failureType.name,
                )
            } else {
                CreateImageResponse(
                    success = true,
                    image = Image(
                        token = Token.generate<IMAGE>().id,
                        url = request.imageUrl,
                        sequence = request.sequence,
                        type = request.type,
                    ),
                )
            }
        }
    }
    private val pusher = FaireProductImagePusher(
        transactor = mockk<Transactor>(),
        brandFaireInternalClient = imageClient,
        brandLinkScoping = brandLinkScoping,
    )

    @Test
    fun `keeps the product-level entry and emits nothing when a product and option image share an externalId`() {
        val callbacks = MissingImageCallbacks()

        val tokens = pusher.pushImagesToFaire(
            idempotenceTokenPrefix = IDEMPOTENCE_TOKEN_PREFIX,
            imageDataForImport = listOf(
                productImage(externalId = SHARED_EXTERNAL_ID, sequence = 3L),
                optionImage(externalId = SHARED_EXTERNAL_ID),
            ),
            onFirstImageMissing = callbacks::onFirst,
            onAnyImageMissing = callbacks::onAny,
            onAllImagesMissing = callbacks::onAll,
        )

        assertThat(createImageRequests).hasSize(1)
        with(createImageRequests.single()) {
            assertThat(type).isEqualTo(Image.Type.PRODUCT)
            assertThat(sequence).isEqualTo(3L)
            assertThat(imageUrl).isEqualTo(PRODUCT_IMAGE_URL)
            assertThat(idempotenceToken).isEqualTo("$IDEMPOTENCE_TOKEN_PREFIX:$SHARED_EXTERNAL_ID")
        }
        assertThat(tokens).containsOnlyKeys(SHARED_EXTERNAL_ID)
        callbacks.assertNoMissingImageEmissions()
    }

    @Test
    fun `does not emit missing-image callbacks when one image is shared across several options`() {
        val callbacks = MissingImageCallbacks()

        val tokens = pusher.pushImagesToFaire(
            idempotenceTokenPrefix = IDEMPOTENCE_TOKEN_PREFIX,
            imageDataForImport = listOf(
                optionImage(externalId = SHARED_EXTERNAL_ID),
                optionImage(externalId = SHARED_EXTERNAL_ID),
                optionImage(externalId = SHARED_EXTERNAL_ID),
            ),
            onFirstImageMissing = callbacks::onFirst,
            onAnyImageMissing = callbacks::onAny,
            onAllImagesMissing = callbacks::onAll,
        )

        assertThat(createImageRequests).hasSize(1)
        assertThat(tokens).containsOnlyKeys(SHARED_EXTERNAL_ID)
        callbacks.assertNoMissingImageEmissions()
    }

    @Test
    fun `emits any and total when IMAGE_NOT_FOUND occurs among distinct images`() {
        val callbacks = MissingImageCallbacks()
        failUrls[OTHER_IMAGE_URL] = CreateImageResponse.FailureType.IMAGE_NOT_FOUND

        val tokens = pusher.pushImagesToFaire(
            idempotenceTokenPrefix = IDEMPOTENCE_TOKEN_PREFIX,
            imageDataForImport = listOf(
                productImage(externalId = SHARED_EXTERNAL_ID, sequence = 1L),
                productImage(externalId = OTHER_EXTERNAL_ID, sequence = 2L, url = OTHER_IMAGE_URL),
            ),
            onFirstImageMissing = callbacks::onFirst,
            onAnyImageMissing = callbacks::onAny,
            onAllImagesMissing = callbacks::onAll,
        )

        assertThat(createImageRequests).hasSize(2)
        assertThat(tokens).containsOnlyKeys(SHARED_EXTERNAL_ID)
        with(callbacks) {
            assertThat(firstCount).isEqualTo(0)
            assertThat(anyCount).isEqualTo(1)
            assertThat(allCount).isEqualTo(0)
            assertThat(missingCount).isEqualTo(1)
        }
    }

    @Test
    fun `emits all when every image fails`() {
        val callbacks = MissingImageCallbacks()
        failUrls[PRODUCT_IMAGE_URL] = CreateImageResponse.FailureType.IMAGE_NOT_FOUND
        failUrls[OTHER_IMAGE_URL] = CreateImageResponse.FailureType.IMAGE_NOT_FOUND

        pusher.pushImagesToFaire(
            idempotenceTokenPrefix = IDEMPOTENCE_TOKEN_PREFIX,
            imageDataForImport = listOf(
                productImage(externalId = SHARED_EXTERNAL_ID, sequence = 1L),
                productImage(externalId = OTHER_EXTERNAL_ID, sequence = 2L, url = OTHER_IMAGE_URL),
            ),
            onFirstImageMissing = callbacks::onFirst,
            onAnyImageMissing = callbacks::onAny,
            onAllImagesMissing = callbacks::onAll,
        )

        with(callbacks) {
            assertThat(firstCount).isEqualTo(1)
            assertThat(anyCount).isEqualTo(1)
            assertThat(allCount).isEqualTo(1)
            assertThat(missingCount).isEqualTo(2)
        }
    }

    @Test
    fun `emits first when the first image fails`() {
        val callbacks = MissingImageCallbacks()
        failUrls[PRODUCT_IMAGE_URL] = CreateImageResponse.FailureType.IMAGE_NOT_FOUND

        val tokens = pusher.pushImagesToFaire(
            idempotenceTokenPrefix = IDEMPOTENCE_TOKEN_PREFIX,
            imageDataForImport = listOf(
                productImage(externalId = SHARED_EXTERNAL_ID, sequence = 1L),
                productImage(externalId = OTHER_EXTERNAL_ID, sequence = 2L, url = OTHER_IMAGE_URL),
            ),
            onFirstImageMissing = callbacks::onFirst,
            onAnyImageMissing = callbacks::onAny,
            onAllImagesMissing = callbacks::onAll,
        )

        assertThat(tokens).containsOnlyKeys(OTHER_EXTERNAL_ID)
        with(callbacks) {
            assertThat(firstCount).isEqualTo(1)
            assertThat(anyCount).isEqualTo(1)
            assertThat(allCount).isEqualTo(0)
            assertThat(missingCount).isEqualTo(1)
        }
    }

    @ParameterizedTest
    @EnumSource(CreateImageResponse.FailureType::class)
    fun `skips the image for every known failure type without propagating an exception`(
        failureType: CreateImageResponse.FailureType,
    ) {
        val callbacks = MissingImageCallbacks()
        failUrls[PRODUCT_IMAGE_URL] = failureType

        val tokens = pusher.pushImagesToFaire(
            idempotenceTokenPrefix = IDEMPOTENCE_TOKEN_PREFIX,
            imageDataForImport = listOf(productImage(externalId = SHARED_EXTERNAL_ID, sequence = 1L)),
            onFirstImageMissing = callbacks::onFirst,
            onAnyImageMissing = callbacks::onAny,
            onAllImagesMissing = callbacks::onAll,
        )

        assertThat(tokens).isEmpty()
        assertThat(callbacks.allCount).isEqualTo(1)
    }

    @Test
    fun `skips the image when the failure type is absent`() {
        val callbacks = MissingImageCallbacks()
        every { imageClient.createImage(any()) } returns CreateImageResponse(success = false, failureType = null)

        val tokens = pusher.pushImagesToFaire(
            idempotenceTokenPrefix = IDEMPOTENCE_TOKEN_PREFIX,
            imageDataForImport = listOf(productImage(externalId = SHARED_EXTERNAL_ID, sequence = 1L)),
            onFirstImageMissing = callbacks::onFirst,
            onAnyImageMissing = callbacks::onAny,
            onAllImagesMissing = callbacks::onAll,
        )

        assertThat(tokens).isEmpty()
        assertThat(callbacks.allCount).isEqualTo(1)
    }

    private fun productImage(
        externalId: String,
        sequence: Long,
        url: String = PRODUCT_IMAGE_URL,
    ): ImageDataForImport {
        return ImageDataForImport(
            externalId = externalId,
            url = url,
            sequence = sequence,
            type = Image.Type.PRODUCT,
        )
    }

    private fun optionImage(externalId: String): ImageDataForImport {
        return ImageDataForImport(
            externalId = externalId,
            url = OPTION_IMAGE_URL,
            sequence = 1L,
            type = Image.Type.PRODUCT_OPTION,
        )
    }

    private class MissingImageCallbacks {
        var firstCount = 0
        var anyCount = 0
        var allCount = 0
        var missingCount = 0

        fun onFirst() {
            firstCount += 1
        }

        fun onAny(
            imageDataForImport: List<ImageDataForImport>,
            imageTokensByExternalId: Map<String, Token<IMAGE>>,
        ) {
            anyCount += 1
            missingCount = imageDataForImport.size - imageTokensByExternalId.size
        }

        fun onAll() {
            allCount += 1
        }

        fun assertNoMissingImageEmissions() {
            assertThat(firstCount).isEqualTo(0)
            assertThat(anyCount).isEqualTo(0)
            assertThat(allCount).isEqualTo(0)
            assertThat(missingCount).isEqualTo(0)
        }
    }
}
