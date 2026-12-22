package com.faire.core.event

/**
 * This annotation is meant to be used to temporarily exempt entities from replicated entity write enforcer checks.
 */
annotation class ReplicatedEntityWriteEnforcerException(val jiraTicket: String, val exceptionReason: String)
