package com.faire.layout.users

import com.faire.layout.actions.seo.PageJsonLdAction
import com.faire.layout.seo.AeoArticleSchemaResponse
import com.faire.misk.testers.AuthenticatedTester

internal interface PageJsonLdUserTester : AuthenticatedTester {
    val pageJsonLdAction: PageJsonLdAction

    fun getAeoArticleSchema(urlIdentifier: String): AeoArticleSchemaResponse {
        return pageJsonLdAction.getAeoArticleSchema(urlIdentifier)
    }
}
