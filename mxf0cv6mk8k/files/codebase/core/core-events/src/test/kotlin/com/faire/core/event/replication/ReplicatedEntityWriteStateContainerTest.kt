package com.faire.core.event.replication

import com.faire.core.event.replication.ReplicatedEntityWriteStateContainer.EnforcementState.ALLOWED
import com.faire.core.event.replication.ReplicatedEntityWriteStateContainer.EnforcementState.BLOCKED
import com.faire.core.event.replication.ReplicatedEntityWriteStateContainer.EnforcementState.EXCEPTIONALLY_ALLOWED
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.EVENTS)
internal class ReplicatedEntityWriteStateContainerTest {
    @Test
    fun `getWriteEnforcementState returns disallowed by default`() {
        val enforcer = ReplicatedEntityWriteStateContainer()

        assertThat(enforcer.getWriteEnforcementState()).isEqualTo(BLOCKED)
    }

    @Test
    fun `getWriteEnforcementState returns Allowed when called inside an allow block`() {
        val enforcer = ReplicatedEntityWriteStateContainer()

        enforcer.allowReplicatedEntityWrites {
            assertThat(enforcer.getWriteEnforcementState()).isEqualTo(ALLOWED)
        }
    }

    @Test
    fun `getWriteEnforcementState returns exceptionally allowed when called inside exceptionallyAllowReplicatedEntityWrites`() {
        val enforcer = ReplicatedEntityWriteStateContainer()

        enforcer.exceptionallyAllowReplicatedEntityWrites {
            assertThat(enforcer.getWriteEnforcementState()).isEqualTo(EXCEPTIONALLY_ALLOWED)
        }
    }

    @Test
    fun `getWriteEnforcementState correctly nests states`() {
        val enforcer = ReplicatedEntityWriteStateContainer()
        enforcer.exceptionallyAllowReplicatedEntityWrites {
            assertThat(enforcer.getWriteEnforcementState()).isEqualTo(EXCEPTIONALLY_ALLOWED)

            enforcer.allowReplicatedEntityWrites {
                assertThat(enforcer.getWriteEnforcementState()).isEqualTo(ALLOWED)
            }

            enforcer.exceptionallyAllowReplicatedEntityWrites {
                assertThat(enforcer.getWriteEnforcementState()).isEqualTo(EXCEPTIONALLY_ALLOWED)
            }

            assertThat(enforcer.getWriteEnforcementState()).isEqualTo(EXCEPTIONALLY_ALLOWED)
        }
    }

    @Test
    fun `ALLOWED is allowed and does not throw exception`() {
        assertThat(ALLOWED.allowed).isTrue()
        assertThat(ALLOWED.throwException).isFalse()
    }

    @Test
    fun `BLOCKED is not allowed and throws exception`() {
        assertThat(BLOCKED.allowed).isFalse()
        assertThat(BLOCKED.throwException).isTrue()
    }

    @Test
    fun `EXCEPTIONALLY_ALLOWED is not allowed and does not throw exception`() {
        assertThat(EXCEPTIONALLY_ALLOWED.allowed).isFalse()
        assertThat(EXCEPTIONALLY_ALLOWED.throwException).isFalse()
    }
}
