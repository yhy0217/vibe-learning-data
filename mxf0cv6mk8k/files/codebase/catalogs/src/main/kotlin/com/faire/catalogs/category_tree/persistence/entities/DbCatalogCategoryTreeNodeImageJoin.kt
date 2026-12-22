package com.faire.catalogs.category_tree.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.IMAGE
import com.faire.persistence.DbEntity
import com.faire.persistence.DbEntityCollectionPersistor
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table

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
@Table(name = "category_tree_node_image_joins")
@Immutable
class DbCatalogCategoryTreeNodeImageJoin : DbEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogCategoryTreeNodeImageJoin>
        protected set

    @Column(name = "category_tree_node_token", updatable = false, nullable = false)
    lateinit var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>
        protected set

    @Column(name = "image_token", updatable = false, nullable = false)
    lateinit var imageToken: Token<IMAGE>
        protected set

    companion object {
        fun getForCategoryTreeNode(
            session: ReadSession,
            categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        ): Set<DbCatalogCategoryTreeNodeImageJoin> {
            return session.createYawnCriteria(DbCatalogCategoryTreeNodeImageJoinTable) { joins ->
                addEq(joins.categoryTreeNodeToken, categoryTreeNodeToken)
            }.set()
        }

        fun syncImageTokens(
            session: WriteSession,
            categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
            imageTokens: Collection<Token<IMAGE>>,
        ) {
            DbEntityCollectionPersistor.updateByUniqueIdentifiers(
                currentDbEntities = getForCategoryTreeNode(session, categoryTreeNodeToken),
                createsAndUpdates = imageTokens,
                getUniqueIdentifierFromInput = { it },
                getUniqueIdentifierFromDbEntity = { it.imageToken },
                createDbEntity = { imageToken ->
                    val dbEntity = DbCatalogCategoryTreeNodeImageJoin()
                    dbEntity.id = Id.generate()
                    dbEntity.categoryTreeNodeToken = categoryTreeNodeToken
                    dbEntity.imageToken = imageToken
                    session.save(dbEntity)
                },
                updateDbEntity = { _, _ -> },
                deleteDbEntity = { session.delete(it) },
            )
        }
    }
}
