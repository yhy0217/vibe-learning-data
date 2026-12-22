package com.faire.catalogs.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT_OPTION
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
data class ProductOptionImageJoinId(
    @Column(name = "product_option_token")
    var productOptionToken: Token<PRODUCT_OPTION>,

    @Column(name = "image_token")
    var imageToken: Token<IMAGE>,

    @Transient
    override val id: Id<DbCatalogProductOptionImageJoin> = Id.of(0),
) : CompositeId<DbCatalogProductOptionImageJoin>

/**
 * Joins a [DbCatalogProductOption] to a set of [DbCatalogImage]s by token.  Since these entities are replicated
 * separately, the join by token is lazy and optional.  That is, if a [DbCatalogProductOption] references a
 * [DbCatalogImage] that doesn't yet exist in the local database, it will not appear in [DbCatalogProductOption].images.
 * The join will succeed once the [ImageEvent] has been replicated.
 */
@YawnEntity
@Entity
@Table(name = "product_option_image_joins")
@Immutable
class DbCatalogProductOptionImageJoin :
    DbCompositeKeyEntity<ProductOptionImageJoinId, DbCatalogProductOptionImageJoin> {
    @EmbeddedId
    override lateinit var cid: ProductOptionImageJoinId
        protected set

    val productOptionToken: Token<PRODUCT_OPTION>
        get() = cid.productOptionToken

    val imageToken: Token<IMAGE>
        get() = cid.imageToken

    companion object {
        fun getForProductOption(
            session: ReadSession,
            productOptionToken: Token<PRODUCT_OPTION>,
        ): Set<DbCatalogProductOptionImageJoin> {
            return session.createYawnCriteria(DbCatalogProductOptionImageJoinTable) { productOptionImageJoin ->
                addEq(productOptionImageJoin.cid.productOptionToken, productOptionToken)
            }.set()
        }

        fun syncImageTokens(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            imageTokens: Collection<Token<IMAGE>>,
        ) {
            DbEntityCollectionPersistor.updateByUniqueIdentifiers(
                currentDbEntities = getForProductOption(session, productOptionToken),
                createsAndUpdates = imageTokens,
                getUniqueIdentifierFromInput = { it },
                getUniqueIdentifierFromDbEntity = { it.imageToken },
                createDbEntity = { imageToken ->
                    val dbEntity = DbCatalogProductOptionImageJoin()
                    dbEntity.cid = ProductOptionImageJoinId(productOptionToken, imageToken)
                    session.save(dbEntity)
                },
                updateDbEntity = { _, _ -> },
                deleteDbEntity = { session.delete(it) },
            )
        }
    }
}
