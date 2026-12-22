@file:TagProductArea(ProductArea.PRODUCT_IMAGE_MANAGEMENT)

package com.faire.catalogs.persistence.replicated.entities

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.event.MigratingId
import com.faire.core.event.ReplicatedEntityWriteEnforcerException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toTagName
import com.faire.images.ImageEvent
import com.faire.images.ImageWireable
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.privacy.redaction.RedactionPolicy
import com.faire.privacy.redaction.RedactionPolicy.Policy.EMPTY_STRING
import com.faire.privacy.redaction.RedactionPolicy.Policy.NULLIFY
import com.faire.proto.data.Image
import com.faire.retailers.internal_service.InternalImage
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
import javax.persistence.Version
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

@YawnEntity
@BatchSize(size = 100)
@Entity(name = "images")
@Table(name = "images")
@ReplicatedEntityWriteEnforcerException(
    jiraTicket = "FD-248631",
    exceptionReason = """
        This entity is updated in product manager, which needs to be refactored to use RPCs + consume events
        """,
)
class DbCatalogImage :
    DbTimestampedEntity(),
    DbExposedEntity<IMAGE>,
    Wireable<Image>,
    ImageWireable,
    DbReplicatedEntity<ImageEvent>,
    DbImageEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogImage>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false, nullable = false)
    @MigratingId
    override lateinit var token: Token<IMAGE>

    @Column
    override var width: Long? = null

    @Column
    override var height: Long? = null

    @Column
    override var sequence: Long? = null

    @Column(nullable = false)
    @RedactionPolicy(policy = EMPTY_STRING)
    override var url: String = ""
        set(value) {
            if (originalUrl == null) {
                originalUrl = value
            }
            field = value
        }

    override val httpUrl: HttpUrl
        get() = url.toHttpUrl()

    @Column
    @RedactionPolicy(policy = NULLIFY)
    var originalUrl: String? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    @RedactionPolicy(policy = NULLIFY)
    override var type: Image.Type? = null
        protected set

    /**
     * Hibernate wraps this in a PersistentSet on load. Kotlin's `+=` / `-=` operators on an
     * immutable Set create a new plain Set, orphaning the PersistentSet. Hibernate treats that as
     * a full collection replacement and issues DELETE-all + INSERT-all on `image_tags` at flush
     * time, even when the logical contents are unchanged. All mutators below guard against no-op
     * changes to preserve the PersistentSet reference and avoid unnecessary churn.
     */
    @ElementCollection(fetch = FetchType.EAGER, targetClass = String::class)
    @CollectionTable(name = "image_tags", joinColumns = [JoinColumn(name = "image_id")])
    @Column(name = "tag")
    override var tags = setOf<String>()
        protected set

    @Column
    var ownerUserToken: Token<USER>? = null

    fun isImageWide(): Boolean {
        val width = this.width
        val height = this.height

        return !(height == null || width == null) && width > height
    }

    fun setType(type: Image.Type?): DbCatalogImage {
        if (this.type == type) {
            return this
        }
        val currentType = this.type
        if (currentType != null) {
            tags -= currentType.toTagName()
        }
        this.type = type
        if (type != null && type != Image.Type.TAGGED) {
            addTag(type.toTagName())
        }
        return this
    }

    /**
     * NOTE: This is only for event replication.  If you want to edit image tags on catalogs, use [ImageUpdater].
     */
    fun setImageTags(tags: Set<String>) {
        if (this.tags == tags) {
            return
        }
        this.tags = tags
    }

    fun removeTag(tag: String): Set<String> {
        if (tag !in tags) {
            return tags
        }
        tags -= tag
        return tags
    }

    fun addTag(tag: String): Set<String> {
        if (tag in tags) {
            return tags
        }
        tags += tag
        return tags
    }

    override fun sync(event: ImageEvent) {
        token = event.token
        url = event.url
        originalUrl = event.originalUrl
        setImageTags(event.tags)
        type = event.type
        width = event.width
        height = event.height
        sequence = event.sequence
        ownerUserToken = event.ownerUserToken
    }

    /**
     * Returns whether [sync] would change this image, ignoring [sourceVersion]. Compare any field that [sync] starts
     * writing, or events that change only that field won't bump the image's parents.
     */
    internal fun hasRelevantChanges(event: ImageEvent): Boolean {
        return url != event.url ||
            originalUrl != event.originalUrl ||
            tags != event.tags ||
            type != event.type ||
            width != event.width ||
            height != event.height ||
            sequence != event.sequence ||
            ownerUserToken != event.ownerUserToken
    }

    override fun initialize(session: WriteSession, event: ImageEvent) {
        id = Id.generate()
    }

    override fun toWire(wireAdapter: WireAdapter): Image {
        return Image(
            token = token.id,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            type = type,
            tags = tags.sorted().toList(),
        )
    }

    fun toInternalImage(): InternalImage {
        return InternalImage(
            token = token.id,
            ownerUserToken = ownerUserToken?.id,
            version = version,
            width = width,
            height = height,
            sequence = sequence,
            url = url,
            originalUrl = originalUrl,
            type = type,
            tags = tags.toList(),
        )
    }

    fun update(
        newSequence: Long,
        newTags: Set<String>,
        newType: Image.Type?,
    ): Boolean {
        if (sequence == newSequence && tags == newTags && type == newType) {
            return false
        }
        sequence = newSequence
        setImageTags(newTags)
        setType(newType)
        return true
    }

    companion object {
        @OptIn(ExperimentalContracts::class)
        @Suppress("MustHaveTypedSessionWithDbEntity") // This is a helper for marking service boundaries
        fun DbImageEntity.asServiceEntity(): DbCatalogImage {
            contract { returns() implies (this@asServiceEntity is DbCatalogImage) }
            return this as DbCatalogImage
        }
    }
}
