package com.faire.seo

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.home.seo.CanonicalUrlCommonUtils
import com.faire.layout.persistence.BrandQueries
import com.faire.layout.seo.OpenGraphMetaData
import com.faire.layout.seo.OpenGraphMetaDataImage
import com.faire.localization.StringTranslator
import com.faire.persistence.Transactor
import com.faire.seo.faire_direct.FaireDirectOgMetaDataFetcher
import com.faire.seo.support.OgImageUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutFaireDirectOgMetaDataFetcher @Inject constructor(
    private val transactor: Transactor,
    private val stringTranslator: StringTranslator,
    private val canonicalUrlCommonUtils: CanonicalUrlCommonUtils,
) : FaireDirectOgMetaDataFetcher {
    override fun getFaireDirectOgMetaData(
        brandToken: Token<BRAND>,
        brandAlias: String,
    ): OpenGraphMetaData? {
        val (name, description, imageUrl) = transactor.callReplicaReadOnly { session ->
            val dbBrand = BrandQueries.findByTokenOrNull(session, brandToken)
            if (dbBrand?.tokenAlias == null) return@callReplicaReadOnly Triple(null, null, null)

            Triple(
                dbBrand.name,
                dbBrand.description,
                dbBrand.squaredImage?.url ?: dbBrand.logoImage?.url,
            )
        }

        if (name == null || imageUrl == null) {
            return null
        }

        return OpenGraphMetaData(
            title = stringTranslator.get(
                "layout.meta_tags.open_graph.faire_direct.title",
                mapOf("brandName" to name),
            ),
            description = description ?: stringTranslator.get(
                "layout.meta_tags.open_graph.faire_direct.description",
            ),
            url = canonicalUrlCommonUtils.canonicalWithPath("direct/$brandAlias"),
            openGraphMetaDataImage = listOf(
                OpenGraphMetaDataImage(url = OgImageUtils.optimizeImageForOg(imageUrl)),
            ),
        )
    }
}
