package com.faire.catalogs.persistence.product_listing_quality.entities

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.MigratingId
import com.faire.images.ImageWireable
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.ReadOnlyEntity
import com.faire.privacy.redaction.RedactionPolicy
import com.faire.privacy.redaction.RedactionPolicy.Policy.EMPTY_STRING
import com.faire.privacy.redaction.RedactionPolicy.Policy.NULLIFY
import com.faire.proto.data.Image
import com.faire.yawn.YawnEntity
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import javax.persistence.CollectionTable
import javax.persistence.Column
import javax.persistence.ElementCollection
import javax.persistence.Entity
import javax.persistence.EntityListeners
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.Table
import javax.persistence.Version
import kotlin.contracts.ExperimentalContracts
import kotlin.contracts.contract

/**
 * Image reference entity for listing quality context.
 * Maps to the canonical images table.
 */
@Entity(name = "listing_quality_images_reference")
@YawnEntity
@Table(name = "images")
@EntityListeners(ReadOnlyEntity::class)
class DbListingQualityImageReference :
    DbTimestampedEntity(),
    DbExposedEntity<IMAGE>,
    Wireable<Image>,
    ImageWireable,
    DbImageEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbListingQualityImageReference>
        protected set

    @Column
    @Version
    var version: Long = 0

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

    @ElementCollection(fetch = FetchType.EAGER, targetClass = String::class)
    @CollectionTable(name = "image_tags", joinColumns = [JoinColumn(name = "image_id")])
    @Column(name = "tag")
    override var tags = setOf<String>()
        protected set

    @Column
    var ownerUserToken: Token<USER>? = null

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
}

@OptIn(ExperimentalContracts::class)
@Suppress("MustHaveTypedSessionWithDbEntity") // this is effectively a wrapper around a cast
fun DbImageEntity.asImageReference(): DbListingQualityImageReference {
    contract { returns() implies (this@asImageReference is DbListingQualityImageReference) }
    @Suppress("UNCHECKED_CAST")
    return this as DbListingQualityImageReference
}
