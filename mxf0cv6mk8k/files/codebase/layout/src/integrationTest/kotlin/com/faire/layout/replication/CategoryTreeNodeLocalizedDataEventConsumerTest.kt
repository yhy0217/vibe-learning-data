package com.faire.layout.replication

import com.faire.categories.CategoryTreeNodeEvent
import com.faire.categories.CategoryTreeNodeLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.persistence.DbCategoryTreeNodeTable
import com.faire.layout.persistence.DbCategoryTreeNode_DbLocalizedDataTable
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class CategoryTreeNodeLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Test
    fun `syncing localized data works correctly`() {
        val categoryTreeNodeToken = Token.generate<CATEGORY_TREE_NODE>()
        val englishEvent = CategoryTreeNodeLocalizedDataEvent(
            version = 1L,
            localeKey = ENGLISH,
            parentToken = categoryTreeNodeToken,
            displayNameTranslation = Translation(text = "Pets", state = TRANSLATED),
            uniqueDisplayNameTranslation = Translation(text = "Pets (Mostly cats)", state = TRANSLATED),
        )
        eventBus.simulatePublish(englishEvent)

        val frenchEvent = CategoryTreeNodeLocalizedDataEvent(
            version = 1L,
            localeKey = FRENCH,
            parentToken = categoryTreeNodeToken,
            displayNameTranslation = Translation(text = "Animaux Domestiques", state = TRANSLATED),
            uniqueDisplayNameTranslation = null,
        )
        eventBus.simulatePublish(frenchEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEnglishData = session.createYawnCriteria(DbCategoryTreeNode_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.categoryTreeNodeToken, categoryTreeNodeToken)
                addEq(localizedData.cid.localeId, ENGLISH)
            }.uniqueResult()!!
            assertThat(dbEnglishData.displayName).isEqualTo(englishEvent.displayNameTranslation.text)
            assertThat(dbEnglishData.uniqueDisplayName).isEqualTo(englishEvent.uniqueDisplayNameTranslation!!.text)

            val dbFrenchData = session.createYawnCriteria(DbCategoryTreeNode_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.categoryTreeNodeToken, categoryTreeNodeToken)
                addEq(localizedData.cid.localeId, FRENCH)
            }.uniqueResult()!!
            assertThat(dbFrenchData.displayName).isEqualTo(frenchEvent.displayNameTranslation.text)
            assertThat(dbFrenchData.uniqueDisplayName).isNull()
        }

        val event = CategoryTreeNodeEvent(
            token = categoryTreeNodeToken,
            version = 1L,
            parentNodeToken = null,
            position = 1,
            urlId = "pets|turtle",
            categoryTreeName = "FAIRE_CATEGORY_TREE",
            active = true,
            deleted = false,
            pathIdentifier = "pets|turtle",
            treeLevel = 2,
            images = setOf(),
            englishDisplayName = "Turtle",
        )
        eventBus.simulatePublish(event)

        transactor.callReplicaReadOnly { session ->
            val dbCategoryTreeNode = session.createYawnCriteria(DbCategoryTreeNodeTable) { categoryTreeNode ->
                addEq(categoryTreeNode.token, categoryTreeNodeToken)
            }.uniqueResult()!!
            assertThat(dbCategoryTreeNode.localizedData.map { it.cid.localeId }).containsExactlyInAnyOrder(ENGLISH, FRENCH)
        }
    }
}
