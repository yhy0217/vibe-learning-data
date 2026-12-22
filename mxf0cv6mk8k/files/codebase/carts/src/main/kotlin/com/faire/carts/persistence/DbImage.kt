package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.toToken
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Image
import com.faire.yawn.YawnEntity
import com.faire.yawn.query.YawnLockMode
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import javax.persistence.CollectionTable
import javax.persistence.Column
import javax.persistence.ElementCollection
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.IdClass
import javax.persistence.JoinColumn
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "images")
@IdClass(DbImage.PrimaryKey::class)
internal class DbImage : DbExposedEntity<IMAGE>, DbImageEntity, Wireable<Image> {
    // This is a workaround so we can make `token` the primary key
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbImage> {
        @Column(name = "token")
        private lateinit var token: Token<IMAGE>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<IMAGE>
        protected set

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbImage> = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var width: Long? = null
        protected set

    @Column
    override var height: Long? = null
        protected set

    @Column
    override var sequence: Long? = null
        protected set

    @Column(nullable = false)
    lateinit var url: String
        protected set

    override val httpUrl: HttpUrl
        get() = url.toHttpUrl()

    @Column
    @Enumerated(EnumType.STRING)
    override var type: Image.Type? = null
        protected set

    @ElementCollection(fetch = FetchType.LAZY)
    @CollectionTable(
        name = "image_tags",
        joinColumns = [JoinColumn(name = "image_token", referencedColumnName = "token")],
    )
    @Column(name = "tag")
    override var tags = mutableSetOf<String>()
        protected set

    override fun toWire(wireAdapter: WireAdapter): Image {
        return Image(
            token = token.id,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            type = type,
            tags = tags.toList(),
        )
    }

    private fun sync(image: Image) {
        url = image.url!!
        type = image.type
        width = image.width
        height = image.height
        sequence = image.sequence

        tags.clear()
        tags.addAll(image.tags.toSet())
    }

    private fun hasChanged(image: Image): Boolean {
        return (
            url != image.url
                || type != image.type
                || width != image.width
                || height != image.height
                || sequence != image.sequence
                || tags.toSet() != image.tags.toSet()
            )
    }

    fun toImage(): Image {
        return Image(
            token = token.id,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            type = type,
            tags = tags.toList(),
        )
    }

    internal object Factory {
        fun maybeCreate(session: WriteSession, images: List<Image>): List<DbImage> {
            val existingImages = images.chunked(CrdbConstants.IN_CLAUSE_CHUNK_SIZE).flatMap { chunk ->
                session.createYawnCriteria(DbImageTable) { dbImages ->
                    addIn(dbImages.token, chunk.map { it.token!!.toToken<IMAGE>() })
                }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
                    .list()
            }.associateBy { it.token }

            return images.map { image ->
                val token = image.token!!.toToken<IMAGE>()
                val existingImage = existingImages[token]

                if (existingImage != null) {
                    // Return early if nothing has changed to reduce contention
                    // We currently see a lot of `OptimisticLockException` on `images`
                    if (existingImage.hasChanged(image)) {
                        existingImage.sync(image)
                    }
                    return@map existingImage
                }

                val dbImage = DbImage()
                dbImage.token = token
                dbImage.sync(image)
                session.save(dbImage)
                return@map dbImage
            }
        }

        fun maybeCreate(
            session: WriteSession,
            image: Image,
        ): DbImage {
            return maybeCreate(session, listOf(image)).single()
        }
    }
}
