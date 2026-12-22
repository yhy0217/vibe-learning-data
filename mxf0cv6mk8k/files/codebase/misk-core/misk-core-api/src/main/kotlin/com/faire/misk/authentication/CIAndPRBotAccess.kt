package com.faire.misk.authentication

/**
 * Grants access to CI automation (FAIRE_CI) and PR bot services (pr-bot, slack-bot, github-bot, etc.).
 *
 * Use this annotation on endpoints that should be accessible by automated CI systems and bot services.
 * Configured in [SandboxServiceAuthModule].
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class CIAndPRBotAccess
