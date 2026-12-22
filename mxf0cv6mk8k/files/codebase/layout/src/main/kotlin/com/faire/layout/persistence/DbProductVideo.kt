package com.faire.layout.persistence

import com.faire.catalogs.videos.ProductVideoEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_VIDEO
import com.faire.common.TokenType.VIDEO
import com.faire.common.toToken
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.Image
import com.faire.proto.data.Video
import com.faire.proto.video.ProductVideo
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "product_videos")
internal class DbProductVideo :
    DbExposedEntity<PRODUCT_VIDEO>,
    DbReplicatedEntity<ProductVideoEvent>,
    SerializableForHibernateBugHHH7668 {
    @Transient
    override val id: Id<DbProductVideo> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<PRODUCT_VIDEO>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "video_id", nullable = false)
    var videoId: Long = 0
        protected set

    @Column(name = "product_token", nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    lateinit var state: String
        protected set

    @Column(name = "is_deleted", nullable = false)
    var isDeleted: Boolean = false
        protected set

    @Column(name = "source_created_at")
    var sourceCreatedAt: DateTime? = null
        protected set

    @Column(name = "source_updated_at")
    var sourceUpdatedAt: DateTime? = null
        protected set

    @Column(name = "first_published_at")
    var firstPublishedAt: DateTime? = null
        protected set

    @Column(name = "import_batch_id")
    var importBatchId: String? = null
        protected set

    @Column(name = "video_token")
    var videoToken: Token<VIDEO>? = null
        protected set

    @Column(name = "video_url")
    var videoUrl: String? = null
        protected set

    @Column(name = "video_duration_millis")
    var videoDurationMillis: Long? = null
        protected set

    @Column(name = "video_state")
    var videoState: String? = null
        protected set

    @Column(name = "video_original_file_name")
    var videoOriginalFileName: String? = null
        protected set

    @Column(name = "video_transcoding_progress_percentage")
    var videoTranscodingProgressPercentage: Long? = null
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "thumbnail_image_token")
    var thumbnailImage: DbLayoutImage? = null
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "product_video_generated_thumbnail_images",
        joinColumns = [JoinColumn(name = "product_video_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "image_token")],
    )
    var generatedThumbnailImages = mutableSetOf<DbLayoutImage>()
        protected set

    override fun sync(event: ProductVideoEvent) {
        videoId = event.videoId
        productToken = requireNotNull(event.productToken) {
            "ProductVideoEvent [${event.token}] has no productToken and should have been filtered before syncing"
        }
        brandToken = event.brandToken
        state = event.state
        isDeleted = event.isDeleted
        // Null means the event carries no timestamp rather than that it was cleared, so an event without them cannot
        // blank out already-replicated values. `sourceUpdatedAt` in particular is the published-video sort key.
        sourceCreatedAt = event.createdAt ?: sourceCreatedAt
        sourceUpdatedAt = event.updatedAt ?: sourceUpdatedAt
        firstPublishedAt = event.firstPublishedAt ?: firstPublishedAt
        importBatchId = event.importBatchId ?: importBatchId
        sourceVersion = event.version

        syncVideoMedia(event.video)
    }

    /**
     * A null [video] means the event carries no media rather than that the media was cleared, so the already-replicated
     * values are kept instead of being nulled out. The monolith always populates it; older events and the test
     * fixtures may not.
     */
    private fun syncVideoMedia(video: Video?) {
        if (video == null) {
            return
        }

        videoToken = video.token?.toToken()
        videoUrl = video.url
        videoDurationMillis = video.durationMillis
        videoState = video.state?.name
        videoOriginalFileName = video.originalFileName
        videoTranscodingProgressPercentage = video.transcodingProgressPercentage
    }

    override fun syncChildEntities(session: WriteSession, event: ProductVideoEvent) {
        val video = event.video ?: return

        thumbnailImage = DbLayoutImage.syncImage(session, thumbnailImage, video.thumbnailImage)

        val newGeneratedThumbnailImages = DbLayoutImage.syncImages(
            session = session,
            currentImages = generatedThumbnailImages,
            newImages = video.generatedThumbnailImages.toSet(),
        )
        generatedThumbnailImages.clear()
        generatedThumbnailImages.addAll(newGeneratedThumbnailImages)
    }

    override fun initialize(session: WriteSession, event: ProductVideoEvent) {
        token = event.token
    }

    internal fun hasRelevantChanges(event: ProductVideoEvent): Boolean {
        return videoId != event.videoId ||
            productToken != event.productToken ||
            brandToken != event.brandToken ||
            state != event.state ||
            isDeleted != event.isDeleted ||
            (event.createdAt != null && sourceCreatedAt != event.createdAt) ||
            (event.updatedAt != null && sourceUpdatedAt != event.updatedAt) ||
            (event.firstPublishedAt != null && firstPublishedAt != event.firstPublishedAt) ||
            (event.importBatchId != null && importBatchId != event.importBatchId) ||
            hasVideoMediaChanges(event.video)
    }

    /** Mirrors [syncVideoMedia] and [syncChildEntities]: a null [video] leaves the replicated media untouched. */
    private fun hasVideoMediaChanges(video: Video?): Boolean {
        if (video == null) {
            return false
        }

        return videoToken?.id != video.token ||
            videoUrl != video.url ||
            videoDurationMillis != video.durationMillis ||
            videoState != video.state?.name ||
            videoOriginalFileName != video.originalFileName ||
            videoTranscodingProgressPercentage != video.transcodingProgressPercentage ||
            hasImageChanges(setOfNotNull(thumbnailImage), setOfNotNull(video.thumbnailImage)) ||
            hasImageChanges(generatedThumbnailImages, video.generatedThumbnailImages.toSet())
    }

    private fun hasImageChanges(currentImages: Set<DbLayoutImage>, newImages: Set<Image>): Boolean {
        val currentImagesByToken = currentImages.associateBy { it.token.id }
        val newImagesByToken = newImages.mapNotNull { image -> image.token?.let { it to image } }.toMap()

        return currentImagesByToken.keys != newImagesByToken.keys ||
            newImagesByToken.any { (token, image) -> currentImagesByToken.getValue(token).hasRelevantChanges(image) }
    }

    fun toProto(): ProductVideo {
        return ProductVideo(
            token = token.id,
            createdAt = sourceCreatedAt?.millis,
            updatedAt = sourceUpdatedAt?.millis,
            productToken = productToken.id,
            brandToken = brandToken.id,
            video = toVideoProto(),
            state = ProductVideo.State.valueOf(state),
            firstPublishedAt = firstPublishedAt?.millis,
        )
    }

    private fun toVideoProto(): Video? {
        val videoToken = videoToken ?: return null

        return Video(
            token = videoToken.id,
            url = videoUrl,
            durationMillis = videoDurationMillis,
            state = videoState?.let { Video.State.valueOf(it) },
            originalFileName = videoOriginalFileName,
            transcodingProgressPercentage = videoTranscodingProgressPercentage,
            thumbnailImage = thumbnailImage?.toWire(),
            generatedThumbnailImages = generatedThumbnailImages
                .sortedWith(compareBy({ it.sequence }, { it.token.id }))
                .map { it.toWire() },
        )
    }
}
