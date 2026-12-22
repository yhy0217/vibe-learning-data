package com.faire.layout.users

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.actions.seo.DiscoverPageAction
import com.faire.layout.actions.seo.SeoMetadataAction
import com.faire.layout.seo.SEOMetaDataResponse
import com.faire.misk.testers.AuthenticatedTester
import com.faire.proto.seo.DiscoverPageAIContentResponse

internal interface SeoActionsUserTester : AuthenticatedTester {
    val discoverPageAction: DiscoverPageAction
    val seoMetadataAction: SeoMetadataAction

    fun discoverPageAiContent(query: String): DiscoverPageAIContentResponse {
        return discoverPageAction.discoverPageAIContent(query)
    }

    fun getProductMetaData(productToken: Token<PRODUCT>): SEOMetaDataResponse {
        return seoMetadataAction.getProductMetaData(productToken.id)
    }

    fun getBrandMetaData(brandToken: Token<BRAND>): SEOMetaDataResponse {
        return seoMetadataAction.getBrandMetaData(brandToken.id)
    }

    fun getDiscoverMetaData(query: String): SEOMetaDataResponse {
        return seoMetadataAction.getDiscoverMetaData(query)
    }

    fun getCategoryMetaData(
        navigationPath: String,
        brandValue: String? = null,
        productType: String? = null,
        attributeName: String? = null,
    ): SEOMetaDataResponse {
        return seoMetadataAction.getCategoryMetaData(navigationPath, brandValue, productType, attributeName)
    }

    fun getAeoArticleMetaData(urlIdentifier: String): SEOMetaDataResponse {
        return seoMetadataAction.getAeoArticleMetaData(urlIdentifier)
    }

    fun getSuppliersMetaData(navigationPath: String, brandValue: String? = null): SEOMetaDataResponse {
        return seoMetadataAction.getSuppliersMetaData(navigationPath, brandValue)
    }

    fun getFaireDirectMetaData(brandAlias: String): SEOMetaDataResponse {
        return seoMetadataAction.getFaireDirectMetaData(brandAlias)
    }

    fun getGeneralMetadata(page: String): SEOMetaDataResponse {
        return seoMetadataAction.getGeneralMetadata(page)
    }

    fun getStoreTypeMetaData(storeTypeSlug: String): SEOMetaDataResponse {
        return seoMetadataAction.getStoreTypeMetaData(storeTypeSlug)
    }
}
