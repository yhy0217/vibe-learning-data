package com.faire.carts.persistence

import com.faire.carts.issues.auto_resolution.CartItemIssueMetadata
import com.faire.carts.issues.auto_resolution.ResolutionType
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.CART_ITEM
import com.faire.common.TokenType.CART_ITEM_ISSUE_RESOLUTION
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.proto.data.CartItemIssue
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Entity representing the resolution of a cart item issue.
 * This tracks how cart item issues were resolved, including the resolution type,
 * translation key for client display, and any metadata associated with the resolution.
 */
@YawnEntity
@Entity
@Table(name = "cart_item_issue_resolutions")
internal class DbCartItemIssueResolution :
    DbExposedEntity<CART_ITEM_ISSUE_RESOLUTION>,
    DbTimestampedEntity() {

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CART_ITEM_ISSUE_RESOLUTION>

    // We aren't using `id`. This exists only to play nice with `DbEntity`
    @Transient
    override val id: Id<DbCartItemIssueResolution> = Id.of(0)

    @Column(nullable = false)
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var cartItemToken: Token<CART_ITEM>

    // TODO (quinn): Remove nullability after backfill
    @Column
    var brandCartToken: Token<BRAND_CART>? = null

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var originalIssueReason: CartItemIssue.Reason

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: ResolutionType

    // TODO (quinn) - Drop this column, we can figure out the string key with the cart item issue reason
    @Column(nullable = false)
    lateinit var stringKey: String

    @Column
    @SerializeAsJson
    var metadata: CartItemIssueMetadata? = null

    @Column(nullable = false)
    var isReadyForCleanUp: Boolean = false

    @Column
    override lateinit var createdAt: DateTime

    @Column
    override lateinit var updatedAt: DateTime

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandCartToken: Token<BRAND_CART>,
            cartItemToken: Token<CART_ITEM>,
            originalIssueReason: CartItemIssue.Reason,
            type: ResolutionType,
            stringKey: String,
            metadata: CartItemIssueMetadata? = null,
        ): DbCartItemIssueResolution {
            val resolution = DbCartItemIssueResolution().apply {
                this.token = Token.generate()
                this.brandCartToken = brandCartToken
                this.cartItemToken = cartItemToken
                this.originalIssueReason = originalIssueReason
                this.type = type
                this.stringKey = stringKey
                this.metadata = metadata
            }
            session.save(resolution)
            return resolution
        }
    }
}
