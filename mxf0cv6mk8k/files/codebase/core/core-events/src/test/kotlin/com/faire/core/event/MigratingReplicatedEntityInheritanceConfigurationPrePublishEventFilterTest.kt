package com.faire.core.event

import com.faire.api.isIllegalStateException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class MigratingReplicatedEntityInheritanceConfigurationPrePublishEventFilterTest {
    private val filter = MigratingReplicatedEntityInheritanceConfigurationPrePublishEventFilter()

    @Test
    fun `prohibit PublishableEntity from inheriting directly from DbReplicatedEntity`() {
        assertThatThrownBy {
            filter.allowPublish(DbTestInvalidPublishableEntity())
        }.isIllegalStateException()
            .hasMessageContaining("must not inherit directly from DbReplicatedEntity")
    }

    @Test
    fun `other entities return true`() {
        val entity = DbTestPublishableEntity()
        assertThat(filter.allowPublish(entity)).isTrue()
    }
}
