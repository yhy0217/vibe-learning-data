package com.faire.catalogs.category_tree.persistence.entities

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.persistence.DbEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table

@YawnEntity
@Entity
@Table(name = "category_tree_node_navigation_criteria")
@Immutable
class DbCatalogCategoryTreeNodeNavigationCriteria : DbEntity {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogCategoryTreeNodeNavigationCriteria>
        protected set

    @Column(name = "category_tree_node_token", updatable = false, nullable = false)
    lateinit var categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>
        protected set

    @Column(name = "category_navigation_criteria_token", updatable = false, nullable = false)
    lateinit var categoryNavigationCriteriaToken: Token<CATEGORY_NAVIGATION_CRITERIA>
        protected set

    companion object {
        fun create(
            session: WriteSession,
            categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
            categoryNavigationCriteriaToken: Token<CATEGORY_NAVIGATION_CRITERIA>,
        ): DbCatalogCategoryTreeNodeNavigationCriteria {
            val dbEntity = DbCatalogCategoryTreeNodeNavigationCriteria()
            dbEntity.id = Id.generate()
            dbEntity.categoryTreeNodeToken = categoryTreeNodeToken
            dbEntity.categoryNavigationCriteriaToken = categoryNavigationCriteriaToken
            return session.save(dbEntity)
        }
    }
}
