package com.faire.backfila.client.internal

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BACKFILA)
internal class BackfillNameResolverTest {
    @Test
    fun `resolves the registered backfill that declares the requested name`() {
        val resolved = BackfillNameResolver.resolve(
            previousNamesByRegisteredName = mapOf(
                "com.faire.new_package.FooBackfill" to setOf("com.faire.old_package.FooBackfill"),
                "com.faire.new_package.BarBackfill" to setOf(),
            ),
            requestedName = "com.faire.old_package.FooBackfill",
        )

        assertThat(resolved).isEqualTo("com.faire.new_package.FooBackfill")
    }

    @Test
    fun `resolves a backfill that moved more than once`() {
        val resolved = BackfillNameResolver.resolve(
            previousNamesByRegisteredName = mapOf(
                "com.faire.third.FooBackfill" to setOf("com.faire.first.FooBackfill", "com.faire.second.FooBackfill"),
            ),
            requestedName = "com.faire.first.FooBackfill",
        )

        assertThat(resolved).isEqualTo("com.faire.third.FooBackfill")
    }

    @Test
    fun `resolves a renamed backfill that declares its old name`() {
        val resolved = BackfillNameResolver.resolve(
            previousNamesByRegisteredName = mapOf(
                "com.faire.new_package.RenamedBackfill" to setOf("com.faire.old_package.FooBackfill"),
            ),
            requestedName = "com.faire.old_package.FooBackfill",
        )

        assertThat(resolved).isEqualTo("com.faire.new_package.RenamedBackfill")
    }

    @Test
    fun `resolves nothing for a name that shares a simple name but is not declared`() {
        val resolved = BackfillNameResolver.resolve(
            previousNamesByRegisteredName = mapOf(
                "com.faire.new_package.FooBackfill" to setOf(),
            ),
            requestedName = "com.faire.old_package.FooBackfill",
        )

        assertThat(resolved).isNull()
    }

    @Test
    fun `resolves nothing when several backfills declare the requested name`() {
        val resolved = BackfillNameResolver.resolve(
            previousNamesByRegisteredName = mapOf(
                "com.faire.a.FooBackfill" to setOf("com.faire.old_package.FooBackfill"),
                "com.faire.b.FooBackfill" to setOf("com.faire.old_package.FooBackfill"),
            ),
            requestedName = "com.faire.old_package.FooBackfill",
        )

        assertThat(resolved).isNull()
    }

    @Test
    fun `resolves nothing for a name that is still registered`() {
        val resolved = BackfillNameResolver.resolve(
            previousNamesByRegisteredName = mapOf(
                "com.faire.current.FooBackfill" to setOf(),
                "com.faire.other.FooBackfill" to setOf("com.faire.current.FooBackfill"),
            ),
            requestedName = "com.faire.current.FooBackfill",
        )

        assertThat(resolved).isNull()
    }
}
