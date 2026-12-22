package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient

@YawnEntity
@Entity
@Immutable
@Table(name = "brand_entity_resolution_request_options")
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class DbBrandEntityResolutionRequestOption :
    DbExposedEntity<BRAND_ENTITY_RESOLUTION_REQUEST_OPTION>,
    DbTimestampedEntity() {
    @Transient
    override val id: Id<DbBrandEntityResolutionRequestOption> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    override lateinit var token: Token<BRAND_ENTITY_RESOLUTION_REQUEST_OPTION>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>
        protected set

    @Column(nullable = false, updatable = false)
    var shopifyVariantId: Long = 0
        protected set

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbRequest: DbBrandEntityResolutionRequest,
            shopifyVariantId: Long,
            token: Token<BRAND_ENTITY_RESOLUTION_REQUEST_OPTION> = Token.generate(),
        ): DbBrandEntityResolutionRequestOption {
            return session.save(
                DbBrandEntityResolutionRequestOption().apply {
                    this.token = token
                    this.requestToken = dbRequest.token
                    this.shopifyVariantId = shopifyVariantId
                },
            )
        }
    }
}
