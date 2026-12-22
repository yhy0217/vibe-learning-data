package com.faire.search

import com.faire.enrichment.search.CategoryRedirectCache
import com.faire.layout.persistence.NavigationQueries
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutCategoryRedirectCache @Inject constructor() : CategoryRedirectCache() {
    override fun getGetAllActiveNodesData(session: ReadSession): List<NavigationTreeNodeData> {
        return NavigationQueries.getGetAllActiveNodes(session)
            .map { NavigationTreeNodeData(it.displayName, it.urlId, it.pathIdentifier, it.redirectKeywords) }
    }
}
