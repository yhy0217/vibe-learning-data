package com.faire.layout.users

import com.faire.layout.actions.seo.AeoContentAction
import com.faire.layout.content.GetArticleMetadataPageByCategoryRequest
import com.faire.layout.content.GetArticleMetadataPageRequest
import com.faire.layout.content.GetArticleMetadataPageResponse
import com.faire.layout.content.GetArticleRequest
import com.faire.layout.content.GetArticleResponse
import com.faire.layout.content.GetCategoryContentModulesRequest
import com.faire.layout.content.GetCategoryContentModulesResponse
import com.faire.misk.testers.AuthenticatedTester

internal interface AeoContentUserTester : AuthenticatedTester {
    val aeoContentAction: AeoContentAction

    fun getCategoryContentModules(navigationPathIdentifier: String): GetCategoryContentModulesResponse {
        return aeoContentAction.getCategoryContentModules(
            GetCategoryContentModulesRequest(
                navigationPathIdentifier = navigationPathIdentifier,
            ),
        )
    }

    fun getArticle(urlIdentifier: String): GetArticleResponse {
        return aeoContentAction.getArticle(
            GetArticleRequest(urlIdentifier = urlIdentifier),
        )
    }

    fun getArticleMetadataPage(pageNumber: Int): GetArticleMetadataPageResponse {
        return aeoContentAction.getArticleMetadataPage(
            GetArticleMetadataPageRequest(pageNumber = pageNumber),
        )
    }

    fun getArticleMetadataPageByCategory(
        pageNumber: Int,
        category: String,
    ): GetArticleMetadataPageResponse {
        return aeoContentAction.getArticleMetadataPageByCategory(
            GetArticleMetadataPageByCategoryRequest(
                pageNumber = pageNumber,
                category = category,
            ),
        )
    }
}
