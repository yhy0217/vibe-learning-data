package com.faire.test.shop_integration.image_hashing

import com.faire.core.time.TestClock
import com.faire.images.FakeImageDownloader
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.syncpos.common.persistence.DbPosImageV2Table
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.ShopifyGid
import com.faire.test.shop_integration.BrandsPosTester
import com.faire.test.shop_integration.clients.shopify.FakeProductImagesGraphQLClient
import com.faire.test.shop_integration.clients.shopify.FakeProductImagesGraphQLClient.MediaImageInput
import com.faire.test.shop_integration.clients.shopify.FakeProductsGraphQLClient
import com.faire.test.shop_integration.clients.shopify.entities.ImageMedia
import com.graphql.client.shopify.generated.enums.MediaStatus
import com.squareup.wire.toHttpUrl
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.assertj.core.api.AbstractStringAssert
import org.assertj.core.api.Assertions.assertThat
import java.util.concurrent.TimeUnit
import kotlin.collections.set

/**
 * Helper class for testing image hashing in POS integration.
 *
 * This class provides methods to create a Shopify product with an image, and to assert the image hash.
 * It assumes that only one image is present in the product and only one product is created per test.
 */
@Singleton
class PosImageHashingTestHelper @Inject internal constructor(
    private val transactor: Transactor,
    private val productsGraphQLClient: FakeProductsGraphQLClient,
    private val productImagesGraphQLClient: FakeProductImagesGraphQLClient,
    private val imageDownloader: FakeImageDownloader,
    private val clock: TestClock,
) {
    fun createShopifyProductWithDefaultReadyImage(
        brandsPosTester: BrandsPosTester,
        useNullHashes: Boolean = false,
    ): Long {
        return createShopifyProduct(
            brandsPosTester = brandsPosTester,
            imageUrl = IMAGE_URL,
            imageBytes = IMAGE_BYTES,
            mediaStatus = MediaStatus.READY,
            useNullHashes = useNullHashes,
        )
    }

    fun createShopifyProduct(
        brandsPosTester: BrandsPosTester,
        imageUrl: String?,
        imageBytes: ByteArray?,
        mediaStatus: MediaStatus = MediaStatus.READY,
        useNullHashes: Boolean = false,
    ): Long {
        validateImageUrlAndMediaStatus(imageUrl, mediaStatus)

        val shopifyProduct = productsGraphQLClient.createDefaultProduct(brandsPosTester.posMerchantId, addImage = false)
        val shopifyProductId = ShopifyGid.parseSafeAndGetId(ShopifyGid.Type.PRODUCT, shopifyProduct.id).toLong()

        val imageMedia = productImagesGraphQLClient.updateProductImages(
            merchantId = brandsPosTester.posMerchantId,
            productId = shopifyProductId,
            mediaImages = listOf(MediaImageInput(status = mediaStatus, url = imageUrl)),
        ).media.single() as ImageMedia

        val imageUrl = imageMedia.image?.url
        if (imageUrl != null) {
            imageDownloader.imageBytes[imageUrl.toHttpUrl()] = imageBytes
        }

        brandsPosTester.runShopifyProductPullTasks()

        if (useNullHashes) {
            // Set the image hash to null for testing
            transactor.callPrimary { session ->
                val dbPosProduct = PosProductQueries.singleByExternalId(
                    session = session,
                    posLinkId = brandsPosTester.posLinkId!!,
                    externalId = shopifyProductId.toString(),
                )
                for (dbPosImage in dbPosProduct.imagesV2) {
                    dbPosImage.imageHash = null
                    session.update(dbPosImage)
                }
                session.update(dbPosProduct)
            }
        }

        return shopifyProductId
    }

    fun updateShopifyProductImage(
        brandsPosTester: BrandsPosTester,
        shopifyProductId: Long,
        imageUrl: String?,
        imageBytes: ByteArray?,
        mediaStatus: MediaStatus = MediaStatus.READY,
    ) {
        validateImageUrlAndMediaStatus(imageUrl, mediaStatus)

        val imageMedia = productImagesGraphQLClient.updateProductImages(
            merchantId = brandsPosTester.posMerchantId,
            productId = shopifyProductId,
            mediaImages = listOf(MediaImageInput(status = mediaStatus, url = imageUrl)),
        ).media.single() as ImageMedia

        val imageUrl = imageMedia.image?.url
        if (imageUrl != null) {
            imageDownloader.imageBytes[imageUrl.toHttpUrl()] = imageBytes
        }

        clock.advance(1, TimeUnit.DAYS)

        brandsPosTester.runShopifyProductPullTasks()
    }

    private fun validateImageUrlAndMediaStatus(imageUrl: String?, mediaStatus: MediaStatus) {
        require(imageUrl != null || mediaStatus != MediaStatus.READY) {
            "imageUrl must be set when mediaStatus is READY"
        }
        require(imageUrl == null || mediaStatus == MediaStatus.READY) {
            "mediaStatus must be READY when imageUrl is set"
        }
    }

    fun getImageHash(session: ReadSession): String? {
        return session.withoutIndexChecking {
            session.createYawnProjectedCriteria(DbPosImageV2Table) { image ->
                project(image.imageHash)
            }.uniqueResult()
        }
    }

    fun assertImageHash(block: (AbstractStringAssert<*>) -> Unit) {
        transactor.callPrimary { session -> block(assertThat(getImageHash(session))) }
    }

    companion object {
        const val IMAGE_URL = "https://cdn.shopify.com/s/files/test-image.jpg"
        val IMAGE_BYTES = ByteArray(5)
        const val HASH_OF_IMAGE_BYTES = "8855508aade16ec573d21e6a485dfd0a7624085c1a14b5ecdd6485de0c6839a4"
    }
}
