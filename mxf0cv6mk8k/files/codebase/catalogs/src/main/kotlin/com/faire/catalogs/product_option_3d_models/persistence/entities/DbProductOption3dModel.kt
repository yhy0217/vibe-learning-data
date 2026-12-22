package com.faire.catalogs.product_option_3d_models.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_3D_MODEL
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbSoftDeleteEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.PRODUCT_EDITOR)
@Entity
@Table(name = "product_option_3d_models")
class DbProductOption3dModel :
    DbTimestampedEntity,
    DbExposedEntity<PRODUCT_OPTION_3D_MODEL>,
    DbSoftDeleteEntity {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbProductOption3dModel>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, unique = true, length = 32)
    override lateinit var token: Token<PRODUCT_OPTION_3D_MODEL>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @Column(nullable = false, length = 100)
    @Enumerated(EnumType.STRING)
    var state: ProductOption3dModelState = ProductOption3dModelState.PUBLISHED
        protected set

    @Column(length = 255)
    var glbS3Key: String? = null
        protected set

    @Column(length = 1024)
    var glbCdnUrl: String? = null
        protected set

    @Column(nullable = false, updatable = false, length = 100)
    @Enumerated(EnumType.STRING)
    var source: ProductOption3dModelSource = ProductOption3dModelSource.BRAND_UPLOADED
        protected set

    @Column(nullable = false)
    override var isDeleted: Boolean = false

    @Column
    @Version
    var version: Long = 0
        protected set

    fun markPublished(
        session: WriteSession,
        glbS3Key: String,
        glbCdnUrl: String,
    ) {
        this.state = ProductOption3dModelState.PUBLISHED
        this.glbS3Key = glbS3Key
        this.glbCdnUrl = glbCdnUrl
        session.update(this)
    }

    fun markError(session: WriteSession) {
        this.state = ProductOption3dModelState.ERROR
        session.update(this)
    }

    internal constructor(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        glbS3Key: String?,
        glbCdnUrl: String?,
        token: Token<PRODUCT_OPTION_3D_MODEL>,
        state: ProductOption3dModelState,
        source: ProductOption3dModelSource,
    ) : super() {
        this.id = Id.generate()
        this.token = token
        this.brandToken = brandToken
        this.productToken = productToken
        this.productOptionToken = productOptionToken
        this.state = state
        this.source = source
        this.glbS3Key = glbS3Key
        this.glbCdnUrl = glbCdnUrl
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            productToken: Token<PRODUCT>,
            productOptionToken: Token<PRODUCT_OPTION>,
            glbS3Key: String? = null,
            glbCdnUrl: String? = null,
            token: Token<PRODUCT_OPTION_3D_MODEL> = Token.generate(),
            state: ProductOption3dModelState = ProductOption3dModelState.PUBLISHED,
            source: ProductOption3dModelSource = ProductOption3dModelSource.BRAND_UPLOADED,
        ): DbProductOption3dModel {
            return session.save(
                DbProductOption3dModel(
                    brandToken = brandToken,
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                    glbS3Key = glbS3Key,
                    glbCdnUrl = glbCdnUrl,
                    token = token,
                    state = state,
                    source = source,
                ),
            )
        }
    }
}
