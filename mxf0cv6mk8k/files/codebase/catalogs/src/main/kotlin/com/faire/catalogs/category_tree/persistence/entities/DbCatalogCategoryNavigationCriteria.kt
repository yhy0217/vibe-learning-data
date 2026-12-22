package com.faire.catalogs.category_tree.persistence.entities

import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeNavigationCriteriaQueries
import com.faire.categories.CategoryNavigationCriteriaEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.common.enumValueOrNull
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.CategoryNavigationCriteria
import com.faire.proto.data.CategoryTreeNode
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.NavigationCriteriaKey.NAVIGATION_CRITERIA_KEY_UNKNOWN
import com.faire.proto.languages.Language
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.NotFound
import org.hibernate.annotations.NotFoundAction
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.JoinTable
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "category_navigation_criteria")
class DbCatalogCategoryNavigationCriteria :
    DbEntity,
    DbTimestampedEntity(),
    Wireable<CategoryNavigationCriteria>,
    DbExposedEntity<CATEGORY_NAVIGATION_CRITERIA>,
    DbReplicatedEntity<CategoryNavigationCriteriaEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogCategoryNavigationCriteria>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CATEGORY_NAVIGATION_CRITERIA>
        protected set

    @Column
    lateinit var name: String
        protected set

    @Column
    lateinit var description: String
        protected set

    @Column(name = "setting")
    @Enumerated(EnumType.STRING)
    lateinit var criteriaKey: NavigationCriteriaKey

    @Column
    lateinit var expectedValue: String
        protected set

    @Column(nullable = false)
    var isDefault: Boolean = false
        protected set

    @Column
    var deleted: Boolean = false
        protected set

    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "category_tree_node_navigation_criteria",
        joinColumns = [JoinColumn(name = "category_navigation_criteria_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")],
    )
    @NotFound(action = NotFoundAction.IGNORE)
    // Don't write to this field, write to the join table directly.
    private var linkedCategoryTreeNodes: MutableSet<DbCatalogCategoryTreeNode> = mutableSetOf()

    fun getLinkedCategoryTreeNodes(): Set<DbCatalogCategoryTreeNode> {
        return linkedCategoryTreeNodes
    }

    override fun sync(event: CategoryNavigationCriteriaEvent) {
        this.token = event.token
        this.name = event.name
        this.description = event.description
        this.criteriaKey = enumValueOrNull<NavigationCriteriaKey>(event.setting) ?: NAVIGATION_CRITERIA_KEY_UNKNOWN
        this.expectedValue = event.expectedValue
        this.isDefault = event.isDefault
        this.deleted = event.deleted
    }

    override fun syncChildEntities(session: WriteSession, event: CategoryNavigationCriteriaEvent) {
        CategoryTreeNodeNavigationCriteriaQueries.listByNavigationCriteriaToken(session, event.token)
            .forEach { session.delete(it) }

        for (link in event.linkedCategoryTreeNodeTokens) {
            DbCatalogCategoryTreeNodeNavigationCriteria.create(
                session,
                categoryTreeNodeToken = link,
                categoryNavigationCriteriaToken = token,
            )
        }
    }

    override fun initialize(session: WriteSession, event: CategoryNavigationCriteriaEvent) {
        this.id = Id.generate()
    }

    override fun toWire(wireAdapter: WireAdapter): CategoryNavigationCriteria {
        return CategoryNavigationCriteria(
            token = this.token.id,
            name = this.name,
            description = this.description,
            setting = this.criteriaKey.name,
            expectedValue = this.expectedValue,
            linkedCategoryPathIdentifiers = this.getLinkedCategoryTreeNodes().map { it.pathIdentifier },
            isDefault = this.isDefault,
            linkedCategoryTreeNodes = this.getLinkedCategoryTreeNodes().map { it.toCategoryTreeNode() },
            navigationCriteriaKey = this.criteriaKey,
        )
    }
}

private fun DbCatalogCategoryTreeNode.toCategoryTreeNode(): CategoryTreeNode {
    return CategoryTreeNode(
        id = this.id.id,
        pathIdentifier = this.pathIdentifier,
        displayName = this.englishDisplayName,
        uniqueDisplayName = this.localizedData.firstOrNull { it.language == Language.ENG }
            ?.uniqueDisplayNameTranslation
            ?.text,
    )
}
