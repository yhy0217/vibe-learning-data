package com.faire.pdp.localization

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringsBundleProvider
import com.faire.pdp.LayoutMigratingPdpStringsBundleProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.Properties
import java.util.ServiceLoader

private const val BUNDLE_PATH = "layout_migrating_pdp/strings"
private const val LEGACY_BUNDLE_PATH = "backend_product_details_page/strings"

private val LOCALES = listOf("da", "de", "en", "en_GB", "es", "fr", "it", "nl", "pl", "pt", "sv")

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class LayoutMigratingPdpStringsBundleTest {

    private val classLoader = LayoutMigratingPdpStringsBundleTest::class.java.classLoader

    @Test
    fun `ServiceLoader discovers the pdp provider`() {
        val providers = ServiceLoader.load(StringsBundleProvider::class.java, classLoader).toList()

        assertThat(providers).anySatisfy { provider ->
            assertThat(provider).isInstanceOf(LayoutMigratingPdpStringsBundleProvider::class.java)
            assertThat(provider.bundleResourcePath()).isEqualTo(BUNDLE_PATH)
        }
    }

    @Test
    fun `every locale bundle is readable from this module's own classpath`() {
        assertThat(LOCALES).allSatisfy { locale ->
            assertThat(classLoader.getResource("${BUNDLE_PATH}_$locale.properties"))
                .describedAs("bundle for locale %s", locale)
                .isNotNull()
        }
    }

    @Test
    fun `pdp keys resolve from the bundle rather than from a monolith module`() {
        val properties = Properties()
        classLoader.getResourceAsStream("${BUNDLE_PATH}_en.properties")!!
            .use { properties.load(it.bufferedReader(Charsets.UTF_8)) }

        assertThat(properties.getProperty("pdp.materials.section_title")).isNotBlank()
        assertThat(properties.stringPropertyNames()).anyMatch { it.startsWith("pdp.") }
        assertThat(classLoader.getResource("${LEGACY_BUNDLE_PATH}_en.properties")).isNull()
    }
}
