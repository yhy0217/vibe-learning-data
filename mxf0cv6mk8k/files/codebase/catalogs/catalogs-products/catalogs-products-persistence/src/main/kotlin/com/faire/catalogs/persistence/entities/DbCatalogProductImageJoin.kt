package com.faire.catalogs.persistence.entities

import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient

@Embeddable
data class ProductImageJoinId(
    @Column(name = "product_token")
    var productToken: Token<PRODUCT>,

    @Column(name = "image_token")
    var imageToken: Token<IMAGE>,

    @Transient
    override val id: Id<DbCatalogProductImageJoin> = Id.of(0),
) : CompositeId<DbCatalogProductImageJoin>

/**
 * Joins a [DbCatalogProduct] to a set of [DbCatalogImage]s by token.  Since these entities are replicated separately,
 * the join by token is lazy and optional.  That is, if a [DbCatalogProduct] references a [DbCatalogImage] that doesn't
 * yet exist in the local database, it will not appear in [DbCatalogProduct].images.  The join will succeed once the
 * [ImageEvent] has been replicated.
 */
@YawnEntity
@Entity
@Table(name = "product_image_joins")
@Immutable
class DbCatalogProductImageJoin : DbCompositeKeyEntity<ProductImageJoinId, DbCatalogProductImageJoin> {
    @EmbeddedId
    override lateinit var cid: ProductImageJoinId
        protected set

    val productToken: Token<PRODUCT>
        get() = cid.productToken

    val imageToken: Token<IMAGE>
        get() = cid.imageToken

    companion object {
        fun getForProduct(session: ReadSession, productToken: Token<PRODUCT>): Set<DbCatalogProductImageJoin> {
            return session.createYawnCriteria(DbCatalogProductImageJoinTable) { productImageJoin ->
                addEq(productImageJoin.cid.productToken, productToken)
            }.set()
        }

        fun syncImageTokens(
            session: WriteSession,
            productToken: Token<PRODUCT>,
            imageTokens: Collection<Token<IMAGE>>,
        ) {
            DbEntityCollectionPersistor.updateByUniqueIdentifiers(
                currentDbEntities = getForProduct(session, productToken),
                createsAndUpdates = imageTokens,
                getUniqueIdentifierFromInput = { it },
                getUniqueIdentifierFromDbEntity = { it.imageToken },
                createDbEntity = { imageToken ->
                    val dbEntity = DbCatalogProductImageJoin()
                    dbEntity.cid = ProductImageJoinId(productToken, imageToken)
                    session.save(dbEntity)
                },
                updateDbEntity = { _, _ -> },
                deleteDbEntity = { session.delete(it) },
            )
        }
    }
}
