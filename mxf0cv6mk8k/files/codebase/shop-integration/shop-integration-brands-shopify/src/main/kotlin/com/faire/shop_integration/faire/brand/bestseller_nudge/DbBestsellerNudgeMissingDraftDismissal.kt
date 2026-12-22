package com.faire.shop_integration.faire.brand.bestseller_nudge

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shop_integration.ShopifyMissingDraftDismissActionType
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@Entity
@Table(name = "bestseller_nudge_missing_draft_dismissals")
@YawnEntity
internal class DbBestsellerNudgeMissingDraftDismissal : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    override lateinit var id: Id<DbBestsellerNudgeMissingDraftDismissal>

    @Column
    @Version
    var version: Long = 0

    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>

    @Column(nullable = false, updatable = false)
    lateinit var faireProductToken: Token<PRODUCT>

    @Column(nullable = false)
    lateinit var actionType: String
        protected set

    @Column
    var lastDismissedAt: DateTime? = null
        protected set

    fun recordDismissal(actionType: ShopifyMissingDraftDismissActionType, dismissedAt: DateTime) {
        this.actionType = BestsellerNudgeDismissalActionType.toStorageValue(actionType)
        this.lastDismissedAt = dismissedAt
    }

    object Factory {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            faireProductToken: Token<PRODUCT>,
            actionType: ShopifyMissingDraftDismissActionType,
            dismissedAt: DateTime,
        ): DbBestsellerNudgeMissingDraftDismissal {
            val dismissal = DbBestsellerNudgeMissingDraftDismissal().apply {
                this.id = Id.generate()
                this.brandToken = brandToken
                this.faireProductToken = faireProductToken
                recordDismissal(actionType = actionType, dismissedAt = dismissedAt)
            }
            session.save(dismissal)
            return dismissal
        }
    }
}
