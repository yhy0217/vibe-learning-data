package com.faire.catalogs.persistence.replicated.entities

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.core.event.PublishableEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.products.ProductCertificationEvent
import com.faire.proto.data.ProductCertificationType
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

@YawnEntity
@Entity
@Table(name = "product_certifications")
@TagProductArea(ProductArea.SHIPPING)
class DbProductCertification :
    DbTimestampedEntity,
    DbExposedEntity<TokenType.PRODUCT_CERTIFICATION>,
    PublishableEntity<ProductCertificationEvent> {
    @javax.persistence.Id
    @Column(updatable = false, unique = true)
    override lateinit var token: Token<TokenType.PRODUCT_CERTIFICATION>
        protected set

    @get:Transient
    override val id: Id<DbProductCertification>
        get() = Id.of(0)

    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var certificationType: ProductCertificationType
        protected set

    @Column(nullable = true)
    var deletedAt: DateTime? = null

    @Column
    @Version
    override var version: Long = 0L
        protected set

    private constructor(
        productToken: Token<PRODUCT>,
        certificationType: ProductCertificationType,
    ) : super() {
        this.token = Token.generate<TokenType.PRODUCT_CERTIFICATION>()
        this.productToken = productToken
        this.certificationType = certificationType
    }

    override fun getEvent(wireAdapter: WireAdapter): ProductCertificationEvent {
        return ProductCertificationEvent(
            token = token,
            productToken = productToken,
            deletedAt = deletedAt,
            certificationType = certificationType,
            version = version,
        )
    }

    fun delete(session: WriteSession, deletedAt: DateTime) {
        this.deletedAt = deletedAt
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            certificationType: ProductCertificationType,
        ): DbProductCertification {
            return session.save(
                DbProductCertification(
                    productToken = productToken,
                    certificationType = certificationType,
                ),
            )
        }

        /**
         Creates ProductCertification entities of type `certificationType` for each product token in the `batch`.

         Will undo soft-deletes and create new rows as needed.
         **/
        fun bulkCertifyByType(
            session: WriteSession,
            batch: List<Token<PRODUCT>>,
            certificationType: ProductCertificationType,
        ) {
            val productTokensWithCert = session.createYawnCriteria(DbProductCertificationTable) { cert ->
                addIn(cert.productToken, batch)
                addEq(cert.certificationType, certificationType)
            }.list().map { certificationEntity ->
                certificationEntity.deletedAt = null
                session.save(certificationEntity)
                certificationEntity.productToken
            }
            for (productToken in batch - productTokensWithCert) {
                create(
                    session = session,
                    productToken = productToken,
                    certificationType = certificationType,
                )
            }
        }
    }
}
