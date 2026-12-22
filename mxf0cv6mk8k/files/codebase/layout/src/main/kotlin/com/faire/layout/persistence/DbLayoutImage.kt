package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.filterNotNullKeys
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.images.FastlyImageUtil
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.privacy.redaction.RedactionPolicy
import com.faire.privacy.redaction.RedactionPolicy.Policy.EMPTY_STRING
import com.faire.privacy.redaction.RedactionPolicy.Policy.NULLIFY
import com.faire.proto.data.Image
import com.faire.yawn.YawnEntity
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.hibernate.annotations.BatchSize
import javax.persistence.CollectionTable
import javax.persistence.Column
import javax.persistence.ElementCollection
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@BatchSize(size = 100)
@YawnEntity
@Entity
@Table(name = "images")
internal class DbLayoutImage :
    DbExposedEntity<IMAGE>,
    DbImageEntity,
    SerializableForHibernateBugHHH7668,
    Wireable<Image> {
    @Transient
    override val id: Id<DbLayoutImage> = Id.of(0)

    @javax.persistence.Id
    override lateinit var token: Token<IMAGE>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var width: Long? = null

    @Column
    override var height: Long? = null

    @Column
    override var sequence: Long? = null

    @Column(nullable = false)
    @RedactionPolicy(policy = EMPTY_STRING)
    lateinit var url: String

    override val httpUrl: HttpUrl
        get() = url.toHttpUrl()

    @Column
    var altText: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    @RedactionPolicy(policy = NULLIFY)
    override var type: Image.Type? = null
        protected set

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "image_tags", joinColumns = [JoinColumn(name = "image_token")])
    @Column(name = "tag")
    @BatchSize(size = BATCH_SIZE)
    override var tags = mutableSetOf<String>()
        protected set

    internal constructor() : super()

    private constructor(image: Image) : this() {
        token = image.token!!.toToken()
        sync(image)
    }

    fun toWire(): Image {
        return Image(
            token = token.id,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            optimizedUrl = FastlyImageUtil.buildOptimizeUrl1x1(url, tags),
            type = type,
            tags = tags.sorted().toList(),
            altText = altText,
        )
    }

    /**
     * Syncs the entity with the image data.
     * IMPORTANT: When adding new fields to this method, also update hasRelevantChanges() to include the new field.
     */
    fun sync(image: Image) {
        url = image.url!!

        // Batch update tags
        val newTags = image.tags.toSet()
        if (tags != newTags) {
            tags.clear()
            tags.addAll(newTags)
        }

        type = image.type
        width = image.width
        height = image.height
        sequence = image.sequence
        altText = image.altText
    }

    /**
     * Checks if the image proto contains changes to fields that we care about.
     * This is used to skip unnecessary database updates when image data hasn't actually changed.
     *
     * IMPORTANT: This method must be kept in sync with sync().
     * When adding new fields to sync(), also add them here.
     */
    internal fun hasRelevantChanges(image: Image): Boolean {
        return url != image.url ||
            width != image.width ||
            height != image.height ||
            sequence != image.sequence ||
            altText != image.altText ||
            type != image.type ||
            tags != image.tags.toSet()
    }

    override fun toWire(wireAdapter: WireAdapter): Image {
        return Image(
            token = token.id,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            optimizedUrl = FastlyImageUtil.buildOptimizeUrl1x1(url, tags),
            type = type,
            tags = tags.sorted().toList(),
        )
    }

    object Factory {
        fun create(
            session: WriteSession,
            image: Image,
        ): DbLayoutImage {
            return session.save(DbLayoutImage(image))
        }
    }

    companion object {
        private const val BATCH_SIZE = 100

        fun syncImage(
            session: WriteSession,
            currentImage: DbLayoutImage?,
            newImage: Image?,
        ): DbLayoutImage? {
            return syncImages(
                session = session,
                currentImages = setOfNotNull(currentImage),
                newImages = setOfNotNull(newImage),
            ).singleOrNull()
        }

        fun syncImages(
            session: WriteSession,
            currentImages: Set<DbLayoutImage>,
            newImages: Set<Image>,
        ): Set<DbLayoutImage> {
            if (newImages.isEmpty()) {
                return setOf()
            }

            // Create maps for faster lookups
            val currentImagesByToken = currentImages.associateBy { it.token.id }
            val newImagesByToken = newImages.associateBy { it.token }.filterNotNullKeys()

            val imagesToSave = mutableSetOf<DbLayoutImage>()

            // Update existing images
            for ((token, currentImage) in currentImagesByToken) {
                val matchedImage = newImagesByToken[token]
                if (matchedImage != null) {
                    currentImage.sync(matchedImage)
                    imagesToSave.add(currentImage)
                }
            }

            // Find tokens for new images that don't match existing ones
            val tokensToCreate = newImagesByToken.keys - currentImagesByToken.keys

            if (tokensToCreate.isEmpty()) {
                return imagesToSave
            }

            // Batch query to find any existing images in the database
            val existingDbImages = session.createYawnCriteria(DbLayoutImageTable) { images ->
                addIn(images.token, tokensToCreate.map { it.toToken() })
            }.list().associateBy { it.token.id }

            // Process new images
            for (token in tokensToCreate) {
                val newImage = newImagesByToken[token] ?: continue
                val existingDbImage = existingDbImages[token]

                if (existingDbImage != null) {
                    existingDbImage.sync(newImage)
                    imagesToSave.add(existingDbImage)
                } else {
                    imagesToSave.add(Factory.create(session, newImage))
                }
            }

            return imagesToSave
        }
    }
}
