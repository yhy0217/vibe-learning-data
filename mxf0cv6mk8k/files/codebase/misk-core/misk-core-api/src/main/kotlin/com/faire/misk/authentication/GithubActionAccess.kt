package com.faire.misk.authentication

/**
 * Allow GitHub Actions to access this endpoint via shared secret authentication.
 *
 * Endpoints annotated with this annotation require the X-GITHUB-ACTION-SHARED-SECRET header
 * to contain a valid shared secret that matches the GITHUB_ACTIONS_SHARED_SECRET config value.
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class GithubActionAccess
