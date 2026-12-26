package me.kavishdevar.librepods.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.MediaStore
import me.kavishdevar.librepods.R

data class StemShortcutOption(val target: StemShortcutTarget, val label: String, val detail: String)
data class StemShortcutDescription(val label: String, val available: Boolean)

/** Uses intent-scoped package visibility; never enumerates every installed package. */
class AndroidStemShortcuts(private val context: Context) {
    private val packages = context.packageManager

    fun options(): List<StemShortcutOption> {
        val actions = SupportedStemShortcut.entries.mapNotNull { action ->
            val target = StemShortcutTarget.SystemAction(action)
            if (intentFor(target) == null) null else StemShortcutOption(
                target, actionLabel(action), context.getString(R.string.stem_shortcut_android_action),
            )
        }
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        // ResolveInfo already includes the launcher activity and its application.
        // Re-resolve only the chosen package at selection and again at launch.
        val matches = packages.queryIntentActivities(launcher, PackageManager.ResolveInfoFlags.of(0))
        val seen = HashSet<String>(matches.size)
        val apps = ArrayList<StemShortcutOption>(matches.size)
        for (match in matches) {
            val info = match.activityInfo ?: continue
            val name = info.packageName ?: continue
            if (name in seen || !usable(info) || info.applicationInfo.packageName != name) continue
            seen.add(name)
            val target = StemShortcutTarget.App(name)
            if (StemShortcutCodec.encode(target) == null) continue
            apps += StemShortcutOption(target, label(info.applicationInfo, name), name)
        }
        apps.sortWith(compareBy<StemShortcutOption, String>(String.CASE_INSENSITIVE_ORDER) { it.label }
            .thenBy { it.detail })
        return actions + apps
    }

    private fun label(app: ApplicationInfo, fallback: String): String = try {
        app.loadLabel(packages).toString().lineSequence().first().trim().ifBlank { fallback }
    } catch (_: RuntimeException) {
        fallback
    }

    fun isAvailable(target: StemShortcutTarget): Boolean = intentFor(target) != null

    fun describe(target: StemShortcutTarget): StemShortcutDescription {
        val label = when (target) {
            is StemShortcutTarget.SystemAction -> actionLabel(target.action)
            is StemShortcutTarget.App -> try {
                label(packages.getApplicationInfo(target.packageName, PackageManager.ApplicationInfoFlags.of(0)), target.packageName)
            } catch (_: PackageManager.NameNotFoundException) {
                target.packageName
            } catch (_: RuntimeException) {
                target.packageName
            }
        }
        return StemShortcutDescription(label, isAvailable(target))
    }

    private fun actionLabel(action: SupportedStemShortcut) = context.getString(when (action) {
        SupportedStemShortcut.CAMERA -> R.string.stem_shortcut_camera
        SupportedStemShortcut.ALARMS -> R.string.stem_shortcut_alarms
    })

    fun attempt(activity: Activity, request: StemLaunchRequest, canLaunch: () -> Boolean): StemLaunchAttempt {
        if (!canLaunch()) return StemLaunchAttempt.FAILED
        if (request == StemLaunchRequest.CurrentAssistant) {
            // Public API for the currently configured assistant, including voice-interaction services.
            // The caller must be the foreground activity. A true return still does not prove voice startup.
            return if (activity.showAssist(Bundle())) StemLaunchAttempt.REQUESTED_UNCONFIRMED
            else StemLaunchAttempt.UNAVAILABLE
        }
        val intent = when (request) {
            is StemLaunchRequest.Target -> intentFor(request.target)
            StemLaunchRequest.AssistIntent -> availableIntent(Intent(Intent.ACTION_ASSIST))
            StemLaunchRequest.VoiceCommand -> availableIntent(Intent(Intent.ACTION_VOICE_COMMAND))
            StemLaunchRequest.CurrentAssistant -> null
        } ?: return StemLaunchAttempt.UNAVAILABLE
        // Resolution may cross Binder while the originating connection or request expires.
        if (!canLaunch()) return StemLaunchAttempt.FAILED
        // The pure dispatcher catches disappearing handlers and SecurityException before trying fallback.
        activity.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return StemLaunchAttempt.REQUESTED_UNCONFIRMED
    }

    private fun intentFor(target: StemShortcutTarget): Intent? = try {
        if (StemShortcutCodec.encode(target) == null) null else when (target) {
            is StemShortcutTarget.App -> packages.getLaunchIntentForPackage(target.packageName)
                ?.takeIf { it.component?.packageName == target.packageName }
                ?.let(::availableIntent)
            is StemShortcutTarget.SystemAction -> availableIntent(Intent(when (target.action) {
                SupportedStemShortcut.CAMERA -> MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
                SupportedStemShortcut.ALARMS -> AlarmClock.ACTION_SHOW_ALARMS
            }))
        }
    } catch (_: RuntimeException) {
        null
    }

    private fun availableIntent(intent: Intent): Intent? {
        val info = packages.resolveActivity(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            ?.activityInfo ?: return null
        return intent.takeIf { usable(info) && (it.component == null || info.packageName == it.component?.packageName) }
    }

    private fun usable(info: ActivityInfo): Boolean {
        val app = info.applicationInfo ?: return false
        return info.exported && info.enabled && app.enabled && app.flags and ApplicationInfo.FLAG_SUSPENDED == 0 &&
            (info.permission == null || context.checkSelfPermission(info.permission) == PackageManager.PERMISSION_GRANTED)
    }
}
