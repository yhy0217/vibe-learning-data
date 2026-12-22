package com.faire.catalogs.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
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
data class ProductVariationMapEntryValueImageJoinId(
    @Column(name = "product_variation_map_entry_value_id", updatable = false, nullable = false)
    var productVariationMapEntryValueId: Id<DbCatalogProductVariationMapEntryValue>,

    @Column(name = "image_token", updatable = false, nullable = false)
    var imageToken: Token<IMAGE>,

    @Transient
    override val id: Id<DbCatalogProductVariationMapEntryValueImageJoin> = Id.of(0),
) : CompositeId<DbCatalogProductVariationMapEntryValueImageJoin>

/**
 * This entity allows us to shadow-write a join table based on tokens rather than IDs. Once the token-based join table
 * has been backfilled, we can switch the hibernate entity join to use it, and begin shadow-writing the id-based join
 * table for rollback/deploy safety.  Once the new join table is deployed and stable, we are free to remove the id-
 * based join table completely.
 *
 * Background: in replication, we currently have write contention on the images table since it is being written from
 * multiple consumers. Switching to join-by-token will allow us to have "nullable, token-based joins" for images
 * the way we have done for other replicated entities, since we'll only write to the images table from the ImageEvent
 * consumer, and letting the entities who need to join to images do so via an image token (as an optional/nullable
 * join).
 */
@YawnEntity
@Entity
@Table(name = "product_variation_map_entry_value_image_joins")
@Immutable
class DbCatalogProductVariationMapEntryValueImageJoin :
    DbCompositeKeyEntity<ProductVariationMapEntryValueImageJoinId, DbCatalogProductVariationMapEntryValueImageJoin> {
    @EmbeddedId
    override lateinit var cid: ProductVariationMapEntryValueImageJoinId
        protected set

    val productVariationMapEntryValueId: Id<DbCatalogProductVariationMapEntryValue>
        get() = cid.productVariationMapEntryValueId

    val imageToken: Token<IMAGE>
        get() = cid.imageToken

    companion object {
        fun get(
            session: ReadSession,
            productVariationMapEntryValueId: Id<DbCatalogProductVariationMapEntryValue>,
        ): Set<DbCatalogProductVariationMapEntryValueImageJoin> {
            return session.createYawnCriteria(DbCatalogProductVariationMapEntryValueImageJoinTable) { joins ->
                addEq(joins.cid.productVariationMapEntryValueId, productVariationMapEntryValueId)
            }.set()
        }

        fun syncImageTokens(
            session: WriteSession,
            productVariationMapEntryValueId: Id<DbCatalogProductVariationMapEntryValue>,
            imageTokens: Collection<Token<IMAGE>>,
        ) {
            DbEntityCollectionPersistor.updateByUniqueIdentifiers(
                currentDbEntities = get(session, productVariationMapEntryValueId),
                createsAndUpdates = imageTokens,
                getUniqueIdentifierFromInput = { it },
                getUniqueIdentifierFromDbEntity = { it.imageToken },
                createDbEntity = { imageToken ->
                    val dbEntity = DbCatalogProductVariationMapEntryValueImageJoin()
                    dbEntity.cid = ProductVariationMapEntryValueImageJoinId(
                        productVariationMapEntryValueId = productVariationMapEntryValueId,
                        imageToken = imageToken,
                    )
                    session.save(dbEntity)
                },
                updateDbEntity = { _, _ -> },
                deleteDbEntity = { session.delete(it) },
            )
        }
    }
}
