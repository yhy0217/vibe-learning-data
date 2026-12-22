package com.faire.shop_integration.link.brand.preorder_sync

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.preorder_sync.PreorderClassificationStatus
import com.faire.shop_integration.preorder_sync.PreorderSyncClassifiedProductOptionEvent
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Version

@LoggedEntity
@Entity
@YawnEntity
@Table(name = "preorder_sync_classified_product_options")
@TagProductArea(ProductArea.PREORDERS)
internal class DbPreorderSyncClassifiedProductOption :
    DbEntity,
    DbTimestampedEntity,
    PublishableEntity<PreorderSyncClassifiedProductOptionEvent> {
    internal constructor(
        dbBrandLink: DbBrandLink,
        posProductOptionId: Id<DbPosProductOption>,
        faireProductToken: Token<PRODUCT>,
        faireProductOptionToken: Token<PRODUCT_OPTION>,
        appliedToFaireProductAt: Instant? = null,
    ) : super() {
        this.brandLink = dbBrandLink
        this.posProductOptionId = posProductOptionId
        this.faireProductToken = faireProductToken
        this.faireProductOptionToken = faireProductOptionToken
        this.appliedToFaireProductAt = appliedToFaireProductAt
    }

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbPreorderSyncClassifiedProductOption>

    @Column
    @Version
    override var version: Long = 0
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false, updatable = false)
    lateinit var brandLink: DbBrandLink
        protected set

    @Column(name = "brand_link_id", insertable = false, updatable = false)
    lateinit var brandLinkId: Id<DbBrandLink>
        protected set

    @Column(nullable = false)
    lateinit var posProductOptionId: Id<DbPosProductOption>

    @Column(nullable = false, updatable = false)
    lateinit var faireProductToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var faireProductOptionToken: Token<PRODUCT_OPTION>
        protected set

    /** Never written, so always false. Read [status] instead. */
    @Column(nullable = false)
    var deleted: Boolean = false
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var status: PreorderClassificationStatus = PreorderClassificationStatus.DETECTED_PREORDER
        protected set

    @Column
    var appliedToFaireProductAt: Instant? = null
        protected set

    val isDetectedPreorder: Boolean
        get() = status == PreorderClassificationStatus.DETECTED_PREORDER

    fun updateStatus(newStatus: PreorderClassificationStatus) {
        status = newStatus
    }

    /**
     * Records that the Faire option has its preorder fields: preorder sync set them, or found them already set on
     * Faire, for example by the brand. Keeps the first time it happened and is never cleared. Returns whether the row
     * changed.
     */
    fun recordApplied(appliedToFaireProductAt: Instant): Boolean {
        if (this.appliedToFaireProductAt != null) {
            return false
        }
        this.appliedToFaireProductAt = appliedToFaireProductAt
        return true
    }

    override fun getEvent(wireAdapter: WireAdapter): PreorderSyncClassifiedProductOptionEvent {
        return PreorderSyncClassifiedProductOptionEvent(
            id = id.id,
            version = version,
            faireProductToken = faireProductToken,
            faireProductOptionToken = faireProductOptionToken,
            deleted = deleted,
            status = status,
            appliedToFaireProductAt = appliedToFaireProductAt?.toDateTime(),
        )
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            posProductOptionId: Id<DbPosProductOption>,
            faireProductToken: Token<PRODUCT>,
            faireProductOptionToken: Token<PRODUCT_OPTION>,
            appliedToFaireProductAt: Instant? = null,
        ): DbPreorderSyncClassifiedProductOption {
            return session.save(
                DbPreorderSyncClassifiedProductOption(
                    dbBrandLink = dbBrandLink,
                    posProductOptionId = posProductOptionId,
                    faireProductToken = faireProductToken,
                    faireProductOptionToken = faireProductOptionToken,
                    appliedToFaireProductAt = appliedToFaireProductAt,
                ),
            )
        }
    }
}
