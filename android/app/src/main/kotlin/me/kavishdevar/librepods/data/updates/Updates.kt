package me.kavishdevar.librepods.data.updates

import me.kavishdevar.librepods.BuildConfig
import me.kavishdevar.librepods.database.app.AppStateEntity

internal fun releaseVersion(version: String) = version
    .removeSuffix("-debug")
    .removeSuffix("-foss-preview")
    .removeSuffix("-play")

internal val currentRelease = releaseVersion(BuildConfig.VERSION_NAME)

internal val AppStateEntity.hasUnseenRelease: Boolean
    get() = hasCompletedOnboarding && lastVersionShown?.let(::releaseVersion) != currentRelease

/** Completing the first setup acknowledges the installed release. Re-granting permissions
 * on an existing installation must preserve an unread upgrade notice. */
internal fun AppStateEntity.completeOnboarding() = if (hasCompletedOnboarding) this
    else copy(hasCompletedOnboarding = true, lastVersionShown = currentRelease)
