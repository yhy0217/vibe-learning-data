package com.faire.layout.persistence

import com.faire.categories.CategoryNavigationCriteriaEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_NAVIGATION_CRITERIA
import com.faire.common.enumValueOrNull
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CategoryNavigationCriteria
import com.faire.proto.data.LeanCategoryNavigationCriteria
import com.faire.proto.data.NavigationCriteriaKey
import com.faire.proto.data.NavigationCriteriaKey.NAVIGATION_CRITERIA_KEY_UNKNOWN
import com.faire.yawn.YawnEntity
import org.hibernate.annotations.BatchSize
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
internal class DbCategoryNavigationCriteria :
    DbReplicatedEntity<CategoryNavigationCriteriaEvent>,
    DbExposedEntity<CATEGORY_NAVIGATION_CRITERIA>,
    Wireable<CategoryNavigationCriteria> {
    override val id: Id<DbCategoryNavigationCriteria>
        get() = Id.of(0)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<CATEGORY_NAVIGATION_CRITERIA>
        protected set

    @Column
    lateinit var name: String

    @Column
    lateinit var description: String

    @Column(name = "setting")
    @Enumerated(EnumType.STRING)
    lateinit var criteriaKey: NavigationCriteriaKey

    @Column
    lateinit var expectedValue: String

    @Column(nullable = false)
    var isDefault: Boolean = false
        protected set

    @Column
    var deleted: Boolean = false

    @BatchSize(size = 100)
    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "category_tree_node_navigation_criteria",
        joinColumns = [JoinColumn(name = "category_navigation_criteria_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "category_tree_node_token", referencedColumnName = "token")],
    )
    var linkedCategoryTreeNodes = mutableSetOf<DbCategoryTreeNode>()

    @BatchSize(size = 100)
    @OneToMany(fetch = FetchType.LAZY)
    @JoinTable(
        name = "navigation_tree_node_navigation_criteria",
        joinColumns = [JoinColumn(name = "category_navigation_criteria_token", referencedColumnName = "token")],
        inverseJoinColumns = [JoinColumn(name = "navigation_tree_node_token", referencedColumnName = "token")],
    )
    var linkedNavigationTreeNodes = mutableSetOf<DbNavigationTreeNode>()

    override fun sync(event: CategoryNavigationCriteriaEvent) {
        name = event.name
        description = event.description
        criteriaKey = enumValueOrNull<NavigationCriteriaKey>(event.setting) ?: NAVIGATION_CRITERIA_KEY_UNKNOWN
        expectedValue = event.expectedValue
        isDefault = event.isDefault
        deleted = event.deleted
        sourceVersion = event.version
    }

    override fun syncChildEntities(session: WriteSession, event: CategoryNavigationCriteriaEvent) {
        val dbCategoryTreeNodes = session.createYawnCriteria(DbCategoryTreeNodeTable) { row ->
            addIn(row.token, event.linkedCategoryTreeNodeTokens)
        }.list()
        linkedCategoryTreeNodes.clear()
        linkedCategoryTreeNodes.addAll(dbCategoryTreeNodes)

        val dbNavigationTreeNodes = session.createYawnCriteria(DbNavigationTreeNodeTable) { row ->
            addIn(row.token, event.linkedNavigationTreeNodeTokens)
        }.list()
        linkedNavigationTreeNodes.clear()
        linkedNavigationTreeNodes.addAll(dbNavigationTreeNodes)
    }

    override fun initialize(session: WriteSession, event: CategoryNavigationCriteriaEvent) {
        this.token = event.token
    }

    fun toLeanWire(): LeanCategoryNavigationCriteria {
        return LeanCategoryNavigationCriteria(
            token = this.token.id,
            navigationCriteriaKey = this.criteriaKey,
            expectedValue = this.expectedValue,
            linkedCategoryPathIdentifiers = this.linkedCategoryTreeNodes.map { it.pathIdentifier },
            linkedNavigationPathIdentifiers = this.linkedNavigationTreeNodes.map { it.pathIdentifier },
            isDefault = this.isDefault,
        )
    }

    override fun toWire(wireAdapter: WireAdapter): CategoryNavigationCriteria {
        return CategoryNavigationCriteria(
            token = this.token.id,
            name = this.name,
            description = this.description,
            setting = this.criteriaKey.name,
            expectedValue = this.expectedValue,
            linkedCategoryPathIdentifiers = this.linkedCategoryTreeNodes.map { it.pathIdentifier },
            linkedNavigationPathIdentifiers = this.linkedNavigationTreeNodes.map { it.pathIdentifier },
            isDefault = this.isDefault,
            navigationCriteriaKey = this.criteriaKey,
        )
    }
}
