package com.faire.shop_integration.faire.brand.widget

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "faire_direct_shopify_widget_settings")
internal class DbFaireDirectShopifyWidgetSetting : DbEntity, DbTimestampedEntity() {
    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var id: Id<DbFaireDirectShopifyWidgetSetting>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column(nullable = false)
    lateinit var brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>

    @Column(nullable = false)
    var appProxyEnabled: Boolean = false

    @Column(nullable = false)
    var configurableWholesaleStorefrontEnabled: Boolean = false

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            brandLinkToken: Token<TokenType.RETAILER_POS_BRAND_LINK>,
            appProxyEnabled: Boolean,
        ): DbFaireDirectShopifyWidgetSetting {
            val dbFaireDirectShopifyWidgetSettings = DbFaireDirectShopifyWidgetSetting().apply {
                val now = clock.currentDateTime()
                this.id = Id.generate()
                this.brandLinkToken = brandLinkToken
                this.appProxyEnabled = appProxyEnabled
                this.createdAt = now
                this.updatedAt = now
            }
            session.save(dbFaireDirectShopifyWidgetSettings)

            return dbFaireDirectShopifyWidgetSettings
        }
    }
}
