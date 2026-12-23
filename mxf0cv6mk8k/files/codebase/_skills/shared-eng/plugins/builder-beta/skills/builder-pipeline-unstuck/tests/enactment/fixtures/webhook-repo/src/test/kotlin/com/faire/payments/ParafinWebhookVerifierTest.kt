package com.faire.payments

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class ParafinWebhookVerifierTest {

  private val verifier = ParafinWebhookVerifier(SECRET)

  @Test
  fun `rejects a bad signature`() {
    assertThat(verifier.verify("deadbeef", RAW_BODY)).isFalse()
  }

  companion object {
    private const val SECRET = "whsec_test"
    private const val RAW_BODY = """{"event":"advance.funded"}"""
  }
}
