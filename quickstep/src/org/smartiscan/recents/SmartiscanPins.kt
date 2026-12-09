/*
 * Locked ("pinned") tasks of the Smartisan recents. A11 keeps the flag in the system
 * (PackageManagerSmt.setTaskPersist: the task survives the broom and the process killer); that is P5.1 and
 * goes through smartiscand. Until then the recents only remembers the flag itself (UI only, P1.2): pinned
 * cards show the pin, resist a swipe up and survive the broom, nothing else changes.
 *
 * A11 pins by package and user, so a pin survives the task being recreated.
 */
package org.smartiscan.recents

import android.content.Context
import com.android.systemui.shared.recents.model.Task

object SmartiscanPins {
    private const val PREFS = "smartiscan_recents_pins"

    private fun key(task: Task): String? {
        val pkg = task.key.packageName ?: return null
        return "${task.key.userId}/$pkg"
    }

    @JvmStatic
    fun isPinned(context: Context, task: Task?): Boolean {
        val k = task?.let { key(it) } ?: return false
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(k, false)
    }

    @JvmStatic
    fun setPinned(context: Context, task: Task, pinned: Boolean) {
        val k = key(task) ?: return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().apply {
            if (pinned) putBoolean(k, true) else remove(k)
        }.apply()
    }
}
