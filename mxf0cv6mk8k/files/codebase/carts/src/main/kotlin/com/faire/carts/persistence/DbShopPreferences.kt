package com.faire.carts.persistence

import com.faire.brand.ShopPreferencesEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "shop_preferences")
@IdClass(DbShopPreferences.PrimaryKey::class)
internal class DbShopPreferences : DbReplicatedEntity<ShopPreferencesEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbShopPreferences> {
        @Column
        private lateinit var brandToken: Token<BRAND>
    }

    @javax.persistence.Id
    lateinit var brandToken: Token<BRAND>
        protected set

    @Transient
    override val id: Id<DbShopPreferences> = Id.of(0)

    @Column
    @Version
    protected var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    @RecomputeCartItemIssuesOnUpdate
    var hidePreorderableProducts: Boolean = false
        protected set

    @Column
    var shouldShowVerticalImagery: Boolean = false
        protected set

    @Column
    @RecomputeCartItemIssuesOnUpdate
    var enforcesRestrictionsOnFaireDirect: Boolean = false
        protected set

    override fun sync(event: ShopPreferencesEvent) {
        brandToken = event.brandToken
        hidePreorderableProducts = event.hidePreorderableProducts
        shouldShowVerticalImagery = event.shouldShowVerticalImage ?: false
        enforcesRestrictionsOnFaireDirect = event.enforcesRestrictionsOnFaireDirect == true
    }

    override fun initialize(session: WriteSession, event: ShopPreferencesEvent) = Unit
}
