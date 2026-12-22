package com.faire.layout

import com.faire.core.http.FaireApiConfig
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.data.provider.RedisBackedDataProvider
import com.faire.recommendations.data_providers.ProductPointwiseMutualInformationRecommendationsProvider
import com.faire.recommendations.data_providers.TopBrandCategoryPathIdentifiersProvider
import com.google.inject.Key
import com.google.inject.TypeLiteral
import com.google.inject.spi.Elements
import com.google.inject.spi.LinkedKeyBinding
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.DISCOVERY_RECOMMENDATIONS)
internal class LayoutAppCommonModuleTest {
    @Test
    fun `top brand category paths are registered for dataset loading`() {
        assertThat(redisBackedDataProviderBindings())
            .containsOnlyOnce(Key.get(TopBrandCategoryPathIdentifiersProvider::class.java))
    }

    @Test
    fun `frequently bought together recommendations are registered for dataset loading`() {
        assertThat(redisBackedDataProviderBindings())
            .containsOnlyOnce(Key.get(ProductPointwiseMutualInformationRecommendationsProvider::class.java))
    }

    private fun redisBackedDataProviderBindings(): List<Key<*>> {
        val config = LayoutAppConfig(
            web = WebConfig(port = 0),
            faire_api = FaireApiConfig(host = "localhost"),
        )
        return Elements.getElements(LayoutAppCommonModule(config))
            .asSequence()
            .filterIsInstance<LinkedKeyBinding<*>>()
            .filter { it.key.typeLiteral == object : TypeLiteral<RedisBackedDataProvider<*, *>>() {} }
            .map { it.linkedKey }
            .toList()
    }
}
