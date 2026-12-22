package com.faire.core.event

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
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
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity(name = "test_images")
@Table(name = "test_images")
@TagProductArea(ProductArea.EVENTS)
internal class DbTestImage :
    DbTimestampedEntity(),
    DbExposedEntity<IMAGE>,
    DbImageEntity,
    Wireable<Image> {
    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbTestImage>

    @Column
    @Version
    var version: Long = 0

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<IMAGE>

    @Column
    override var width: Long? = null

    @Column
    override var height: Long? = null

    @Column
    override var sequence: Long? = null

    @Column(nullable = false)
    @RedactionPolicy(policy = EMPTY_STRING)
    var url: String = ""

    @Column
    @Enumerated(EnumType.STRING)
    @RedactionPolicy(policy = NULLIFY)
    override var type: Image.Type? = null

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(name = "test_image_tags", joinColumns = [JoinColumn(name = "image_id")])
    @Column(name = "tag")
    override var tags = mutableSetOf<String>()

    override val httpUrl: HttpUrl
        get() = url.toHttpUrl()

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
}
