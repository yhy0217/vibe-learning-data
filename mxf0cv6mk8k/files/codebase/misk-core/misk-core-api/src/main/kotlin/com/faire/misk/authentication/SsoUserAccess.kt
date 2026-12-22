package com.faire.misk.authentication

/**
 * This annotation itself does NOT make sure the endpoint is only reachable behind SSO. You need to configure ingress
 * sso in platform-configs for that, and then install [com.faire.misk.authentication.SsoAuthModule].
 *
 * You can then get the calling SSO user in [misk.MiskCaller.user].
 */
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION)
annotation class SsoUserAccess(
    /**
     * List of allowed google groups.
     * Only users that are member of one of the allowedGroups are only allowed access.
     * If the list is empty, all users are blocked.
     */
    val allowedGroups: Array<String> = [],
    /**
     * Skip checking the [allowedGroups].
     * By default, the groups above are checked, but are not when the flag is set to true.
     */
    val dontValidateGroups: Boolean = false,
)
