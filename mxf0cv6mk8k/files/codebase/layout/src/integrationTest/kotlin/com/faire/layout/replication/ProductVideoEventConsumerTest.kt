package com.faire.layout.replication

import com.faire.catalogs.videos.ProductVideoEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_VIDEO
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbProductVideoTable
import com.faire.layout.persistence.ProductVideoQueries
import com.faire.layout.product.ProductTileVideoFetcher
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import com.faire.proto.data.Video
import com.faire.proto.video.ProductVideo
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.entry
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val CREATED_AT = DateTime.parse("2026-07-01T00:00:00Z")
private val UPDATED_AT = DateTime.parse("2026-07-02T00:00:00Z")
private val FIRST_PUBLISHED_AT = DateTime.parse("2026-07-03T00:00:00Z")
private const val MAX_PUBLISHED_VIDEOS = 20

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class ProductVideoEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var productTileVideoFetcher: ProductTileVideoFetcher

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        brandToken = testSetupHelper.createBrand().token
        productToken = testSetupHelper.createProductForBrand(brandToken).token
    }

    @Test
    fun `replicates a product video from an event`() {
        val token = "pv_replicated".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(productVideoEvent(token = token, videoId = 42L))

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = session.createYawnCriteria(DbProductVideoTable) { productVideos ->
                addEq(productVideos.token, token)
            }.uniqueResult()!!
            with(dbProductVideo) {
                assertThat(sourceVersion).isEqualTo(1L)
                assertThat(videoId).isEqualTo(42L)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(state).isEqualTo("PUBLISHED")
                assertThat(isDeleted).isFalse()
                assertThat(importBatchId).isNull()
            }

            val published = ProductVideoQueries.findPublishedForProduct(session, productToken)
            assertThat(published.map { it.token }).containsExactly(token)
        }
    }

    @Test
    fun `replicates a product video with an import batch id`() {
        val token = "pv_import_batch".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                videoId = 43L,
                importBatchId = "shopify-oneshot-2026q1",
                video = video(),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = session.createYawnCriteria(DbProductVideoTable) { productVideos ->
                addEq(productVideos.token, token)
            }.uniqueResult()!!
            with(dbProductVideo) {
                assertThat(state).isEqualTo("PUBLISHED")
                assertThat(importBatchId).isEqualTo("shopify-oneshot-2026q1")
            }
        }
    }

    @Test
    fun `updates the replicated import batch id when a newer event carries a different one`() {
        val token = "pv_import_batch_updated".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                videoId = 44L,
                importBatchId = "shopify-oneshot-2026q1",
            ),
        )
        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                version = 2L,
                videoId = 44L,
                importBatchId = "shopify-oneshot-2026q2",
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = session.createYawnCriteria(DbProductVideoTable) { productVideos ->
                addEq(productVideos.token, token)
            }.uniqueResult()!!
            assertThat(dbProductVideo.importBatchId).isEqualTo("shopify-oneshot-2026q2")
        }
    }

    @Test
    fun `keeps the replicated import batch id when a later event carries none`() {
        val token = "pv_import_batch_kept".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                videoId = 45L,
                state = "PROCESSING",
                importBatchId = "shopify-oneshot-2026q1",
            ),
        )
        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                version = 2L,
                videoId = 45L,
                importBatchId = null,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = session.createYawnCriteria(DbProductVideoTable) { productVideos ->
                addEq(productVideos.token, token)
            }.uniqueResult()!!
            with(dbProductVideo) {
                assertThat(state).isEqualTo("PUBLISHED")
                assertThat(importBatchId).isEqualTo("shopify-oneshot-2026q1")
            }
        }
    }

    @Test
    fun `replicates a staged product video with an import batch id`() {
        val token = "pv_staged".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                videoId = 44L,
                state = "STAGED",
                firstPublishedAt = null,
                importBatchId = "shopify-oneshot-2026q1",
                video = video(),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = session.createYawnCriteria(DbProductVideoTable) { productVideos ->
                addEq(productVideos.token, token)
            }.uniqueResult()!!
            with(dbProductVideo) {
                assertThat(state).isEqualTo("STAGED")
                assertThat(importBatchId).isEqualTo("shopify-oneshot-2026q1")
            }
            assertThat(dbProductVideo.toProto().state).isEqualTo(ProductVideo.State.STAGED)
            assertThat(ProductVideoQueries.findPublishedForProduct(session, productToken)).isEmpty()
        }
    }

    @Test
    fun `invalidates the cached tile video lookup for the product it replicates`() {
        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken))).isEmpty()

        eventBus.simulatePublish(
            productVideoEvent(token = "pv_invalidates".toToken<PRODUCT_VIDEO>(), videoId = 1L, video = video()),
        )

        assertThat(productTileVideoFetcher.getTileVideoUrls(setOf(productToken)))
            .containsExactly(entry(productToken, "https://cdn.faire.com/v_replicated.mp4"))
    }

    @Test
    fun `replicates the source timestamps and the video media from an event`() {
        val token = "pv_media".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                videoId = 7L,
                video = video(
                    thumbnailImage = image("img_thumb"),
                    generatedThumbnailImages = listOf(image("img_gen1", sequence = 1L), image("img_gen2", sequence = 2L)),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = ProductVideoQueries.findPublishedForProduct(session, productToken).single()
            with(dbProductVideo.toProto()) {
                assertThat(createdAt).isEqualTo(CREATED_AT.millis)
                assertThat(updatedAt).isEqualTo(UPDATED_AT.millis)
                assertThat(firstPublishedAt).isEqualTo(FIRST_PUBLISHED_AT.millis)
                val videoDetails = video!!
                assertThat(videoDetails.token).isEqualTo("v_replicated")
                assertThat(videoDetails.url).isEqualTo("https://cdn.faire.com/v_replicated.mp4")
                assertThat(videoDetails.durationMillis).isEqualTo(12_000L)
                assertThat(videoDetails.state).isEqualTo(Video.State.PROCESSED)
                assertThat(videoDetails.originalFileName).isEqualTo("original.mov")
                assertThat(videoDetails.transcodingProgressPercentage).isEqualTo(100L)
                assertThat(videoDetails.thumbnailImage!!.token).isEqualTo("img_thumb")
                assertThat(videoDetails.generatedThumbnailImages.map { it.token }).containsExactly("img_gen1", "img_gen2")
            }
        }
    }

    @Test
    fun `updates the replicated video media when a newer event arrives`() {
        val token = "pv_media_updated".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                videoId = 7L,
                video = video(state = Video.State.PROCESSING, generatedThumbnailImages = listOf(image("img_gen1"))),
            ),
        )
        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                version = 2L,
                videoId = 7L,
                video = video(
                    thumbnailImage = image("img_thumb"),
                    generatedThumbnailImages = listOf(image("img_gen2")),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = ProductVideoQueries.findPublishedForProduct(session, productToken).single()
            with(dbProductVideo.toProto().video!!) {
                assertThat(state).isEqualTo(Video.State.PROCESSED)
                assertThat(thumbnailImage!!.token).isEqualTo("img_thumb")
                assertThat(generatedThumbnailImages.map { it.token }).containsExactly("img_gen2")
            }
        }
    }

    @Test
    fun `keeps the replicated media when a later event carries no video payload`() {
        val token = "pv_media_kept".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(
            productVideoEvent(
                token = token,
                videoId = 7L,
                video = video(
                    thumbnailImage = image("img_thumb"),
                    generatedThumbnailImages = listOf(image("img_gen1")),
                ),
            ),
        )
        eventBus.simulatePublish(productVideoEvent(token = token, version = 2L, videoId = 7L, video = null))

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = ProductVideoQueries.findPublishedForProduct(session, productToken).single()
            with(dbProductVideo.toProto().video!!) {
                assertThat(this.token).isEqualTo("v_replicated")
                assertThat(url).isEqualTo("https://cdn.faire.com/v_replicated.mp4")
                assertThat(state).isEqualTo(Video.State.PROCESSED)
                assertThat(thumbnailImage!!.token).isEqualTo("img_thumb")
                assertThat(generatedThumbnailImages.map { it.token }).containsExactly("img_gen1")
            }
        }
    }

    @Test
    fun `keeps the replicated source timestamps when a later event carries none`() {
        val token = "pv_timestamps_kept".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(productVideoEvent(token = token, videoId = 7L))
        eventBus.simulatePublish(
            ProductVideoEvent(
                token = token,
                version = 2L,
                videoId = 7L,
                productToken = productToken,
                brandToken = brandToken,
                state = "PUBLISHED",
                isDeleted = false,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            with(ProductVideoQueries.findPublishedForProduct(session, productToken).single().toProto()) {
                assertThat(createdAt).isEqualTo(CREATED_AT.millis)
                assertThat(updatedAt).isEqualTo(UPDATED_AT.millis)
                assertThat(firstPublishedAt).isEqualTo(FIRST_PUBLISHED_AT.millis)
            }
        }
    }

    @Test
    fun `orders published videos deterministically when the source updatedAt ties`() {
        val firstToken = "pv_tie_a".toToken<PRODUCT_VIDEO>()
        val secondToken = "pv_tie_b".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(productVideoEvent(token = firstToken, videoId = 1L, updatedAt = UPDATED_AT))
        eventBus.simulatePublish(productVideoEvent(token = secondToken, videoId = 2L, updatedAt = UPDATED_AT))

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductVideoQueries.findPublishedForProduct(session, productToken).map { it.token })
                .containsExactly(secondToken, firstToken)
        }
    }

    @Test
    fun `skips events for videos that are not associated with a product`() {
        val token = "pv_unassociated".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(productVideoEvent(token = token, videoId = 42L, productToken = null))

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = session.createYawnCriteria(DbProductVideoTable) { productVideos ->
                addEq(productVideos.token, token)
            }.uniqueResult()
            assertThat(dbProductVideo).isNull()
        }
    }

    @Test
    fun `updates an existing product video when a newer event arrives`() {
        val token = "pv_updated".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(productVideoEvent(token = token, videoId = 42L, state = "PROCESSING"))
        eventBus.simulatePublish(productVideoEvent(token = token, version = 2L, videoId = 42L))

        transactor.callReplicaReadOnly { session ->
            val dbProductVideo = session.createYawnCriteria(DbProductVideoTable) { productVideos ->
                addEq(productVideos.token, token)
            }.uniqueResult()!!
            with(dbProductVideo) {
                assertThat(sourceVersion).isEqualTo(2L)
                assertThat(state).isEqualTo("PUBLISHED")
            }

            assertThat(ProductVideoQueries.findPublishedForProduct(session, productToken).map { it.token })
                .containsExactly(token)
        }
    }

    @Test
    fun `excludes deleted and non-published videos from the published query`() {
        val publishedToken = "pv_published".toToken<PRODUCT_VIDEO>()
        val deletedToken = "pv_deleted".toToken<PRODUCT_VIDEO>()
        val processingToken = "pv_processing".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(productVideoEvent(token = publishedToken, videoId = 1L))
        eventBus.simulatePublish(productVideoEvent(token = deletedToken, videoId = 2L, isDeleted = true))
        eventBus.simulatePublish(productVideoEvent(token = processingToken, videoId = 3L, state = "PROCESSING"))

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductVideoQueries.findPublishedForProduct(session, productToken).map { it.token })
                .containsExactly(publishedToken)
        }
    }

    @Test
    fun `orders the published videos by the source updatedAt descending`() {
        val oldestToken = "pv_oldest".toToken<PRODUCT_VIDEO>()
        val newestToken = "pv_newest".toToken<PRODUCT_VIDEO>()
        val middleToken = "pv_middle".toToken<PRODUCT_VIDEO>()

        eventBus.simulatePublish(productVideoEvent(token = oldestToken, videoId = 1L, updatedAt = UPDATED_AT))
        eventBus.simulatePublish(
            productVideoEvent(token = newestToken, videoId = 2L, updatedAt = UPDATED_AT.plusDays(2)),
        )
        eventBus.simulatePublish(
            productVideoEvent(token = middleToken, videoId = 3L, updatedAt = UPDATED_AT.plusDays(1)),
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductVideoQueries.findPublishedForProduct(session, productToken).map { it.token })
                .containsExactly(newestToken, middleToken, oldestToken)
        }
    }

    @Test
    fun `returns the most recently updated published videos when the product has more than a page of them`() {
        val tokensByAgeAscending = (1..MAX_PUBLISHED_VIDEOS + 1).map { index ->
            val token = "pv_paged_$index".toToken<PRODUCT_VIDEO>()
            eventBus.simulatePublish(
                productVideoEvent(
                    token = token,
                    videoId = index.toLong(),
                    updatedAt = UPDATED_AT.plusDays(index),
                ),
            )
            token
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductVideoQueries.findPublishedForProduct(session, productToken).map { it.token })
                .containsExactlyElementsOf(tokensByAgeAscending.reversed().take(MAX_PUBLISHED_VIDEOS))
        }
    }

    private fun productVideoEvent(
        token: Token<PRODUCT_VIDEO>,
        videoId: Long,
        version: Long = 1L,
        productToken: Token<PRODUCT>? = this.productToken,
        state: String = "PUBLISHED",
        isDeleted: Boolean = false,
        updatedAt: DateTime = UPDATED_AT,
        firstPublishedAt: DateTime? = FIRST_PUBLISHED_AT,
        importBatchId: String? = null,
        video: Video? = null,
    ): ProductVideoEvent {
        return ProductVideoEvent(
            token = token,
            version = version,
            videoId = videoId,
            productToken = productToken,
            brandToken = brandToken,
            state = state,
            isDeleted = isDeleted,
            createdAt = CREATED_AT,
            updatedAt = updatedAt,
            firstPublishedAt = firstPublishedAt,
            importBatchId = importBatchId,
            video = video,
        )
    }
}

private fun video(
    state: Video.State = Video.State.PROCESSED,
    thumbnailImage: Image? = null,
    generatedThumbnailImages: List<Image> = listOf(),
): Video {
    return Video(
        token = "v_replicated",
        url = "https://cdn.faire.com/v_replicated.mp4",
        durationMillis = 12_000L,
        state = state,
        originalFileName = "original.mov",
        transcodingProgressPercentage = 100L,
        thumbnailImage = thumbnailImage,
        generatedThumbnailImages = generatedThumbnailImages,
    )
}

private fun image(token: String, sequence: Long? = null): Image {
    return Image(
        token = token,
        url = "https://cdn.faire.com/$token.jpg",
        width = 640L,
        height = 360L,
        sequence = sequence,
    )
}
