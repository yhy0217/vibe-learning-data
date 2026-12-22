package com.faire.layout.replication

import com.faire.categories.navigations.NavigationTreeNodeLocalizedDataEvent
import com.faire.common.Token
import com.faire.common.TokenType.NAVIGATION_TREE_NODE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbNavigationTreeNodeTable
import com.faire.layout.persistence.DbNavigationTreeNode_DbLocalizedDataTable
import com.faire.localization.LocaleKey.Companion.ENGLISH
import com.faire.localization.LocaleKey.Companion.FRENCH
import com.faire.localization.Translation
import com.faire.localization.Translation.State.TRANSLATED
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.NavigationTreeNode
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.LAYOUT_SERVICE)
internal class NavigationTreeNodeLocalizedDataEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Test
    fun `syncing localized data works correctly`() {
        val navigationTreeNodeToken = Token.generate<NAVIGATION_TREE_NODE>()
        val englishEvent = NavigationTreeNodeLocalizedDataEvent(
            version = 1L,
            localeKey = ENGLISH,
            parentToken = navigationTreeNodeToken,
            displayNameTranslation = Translation(text = "Pets", state = TRANSLATED),
            uniqueDisplayNameTranslation = Translation(text = "Pets (Mostly cats)", state = TRANSLATED),
        )
        eventBus.simulatePublish(englishEvent)

        val frenchEvent = NavigationTreeNodeLocalizedDataEvent(
            version = 1L,
            localeKey = FRENCH,
            parentToken = navigationTreeNodeToken,
            displayNameTranslation = Translation(text = "Animaux Domestiques", state = TRANSLATED),
            uniqueDisplayNameTranslation = null,
        )
        eventBus.simulatePublish(frenchEvent)

        transactor.callReplicaReadOnly { session ->
            val dbEnglishData = session.createYawnCriteria(DbNavigationTreeNode_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.navigationTreeNodeToken, navigationTreeNodeToken)
                addEq(localizedData.cid.localeId, ENGLISH)
            }.uniqueResult()!!
            assertThat(dbEnglishData.displayName).isEqualTo(englishEvent.displayNameTranslation.text)
            assertThat(dbEnglishData.uniqueDisplayName).isEqualTo(englishEvent.uniqueDisplayNameTranslation!!.text)

            val dbFrenchData = session.createYawnCriteria(DbNavigationTreeNode_DbLocalizedDataTable) { localizedData ->
                addEq(localizedData.cid.navigationTreeNodeToken, navigationTreeNodeToken)
                addEq(localizedData.cid.localeId, FRENCH)
            }.uniqueResult()!!
            assertThat(dbFrenchData.displayName).isEqualTo(frenchEvent.displayNameTranslation.text)
            assertThat(dbFrenchData.uniqueDisplayName).isNull()
        }

        testSetupHelper.createNavigationTreeNode(
            token = navigationTreeNodeToken,
            nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
            pathIdentifier = "top_products",
            displayName = "Top Products",
            filters = setOf(),
        )

        transactor.callReplicaReadOnly { session ->
            val dbNavigationTreeNode = session.createYawnCriteria(DbNavigationTreeNodeTable) { navigationTreeNode ->
                addEq(navigationTreeNode.token, navigationTreeNodeToken)
            }.uniqueResult()!!
            assertThat(dbNavigationTreeNode.localizedData.map { it.cid.localeId }).containsExactlyInAnyOrder(ENGLISH, FRENCH)
        }
    }
}
