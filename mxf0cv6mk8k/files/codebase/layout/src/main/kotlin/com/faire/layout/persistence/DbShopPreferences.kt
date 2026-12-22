package com.faire.layout.persistence

import com.faire.brand.ShopPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ShopPreferences
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Entity representing shop preferences for brands.
 * This entity stores configuration settings that affect how shops are displayed and behave.
 */
@Entity
@Table(name = "shop_preferences")
@YawnEntity
internal class DbShopPreferences :
    DbExposedEntity<BRAND>,
    DbReplicatedEntity<ShopPreferencesEvent>,
    Wireable<ShopPreferences> {

    @Transient
    override val id: Id<DbShopPreferences> = Id.of(0)

    override val token: Token<BRAND>
        get() = brandToken

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    var hidePreorderableProducts: Boolean = false
        protected set

    @Column
    var allowsSampleRequests: Boolean = false
        protected set

    @Column(name = "should_show_vertical_image")
    var shouldShowVerticalImage: Boolean = false
        protected set

    @Column
    var enforcesRestrictionsOnFaireDirect: Boolean = false
        protected set

    override fun sync(event: ShopPreferencesEvent) {
        hidePreorderableProducts = event.hidePreorderableProducts
        allowsSampleRequests = event.allowsSampleRequests == true
        sourceVersion = event.version
        shouldShowVerticalImage = event.shouldShowVerticalImage ?: false
        enforcesRestrictionsOnFaireDirect = event.enforcesRestrictionsOnFaireDirect == true
    }

    override fun initialize(session: WriteSession, event: ShopPreferencesEvent) {
        this.brandToken = event.brandToken
    }

    override fun toWire(wireAdapter: WireAdapter): ShopPreferences {
        return ShopPreferences(
            brandToken = brandToken.id,
            hidePreorderableProducts = hidePreorderableProducts,
            allowsSampleRequests = allowsSampleRequests,
            shouldShowVerticalImage = shouldShowVerticalImage,
        )
    }
}
