package com.faire.carts.migrating

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringsBundleProvider
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.ServiceLoader

private const val BUNDLE_PATH = "carts_migrating/strings"

@TagProductArea(ProductArea.CART)
internal class CartsMigratingStringsBundleTest {

    private val classLoader = CartsMigratingStringsBundleTest::class.java.classLoader

    @Test
    fun `ServiceLoader discovers the carts-migrating provider`() {
        val providers = ServiceLoader.load(StringsBundleProvider::class.java, classLoader).toList()

        assertThat(providers).anySatisfy { provider ->
            assertThat(provider).isInstanceOf(CartsMigratingStringsBundleProvider::class.java)
            assertThat(provider.bundleResourcePath()).isEqualTo(BUNDLE_PATH)
        }
    }

    @Test
    fun `the English bundle is readable from this module's own classpath`() {
        assertThat(classLoader.getResource("${BUNDLE_PATH}_en.properties")).isNotNull()
    }
}
