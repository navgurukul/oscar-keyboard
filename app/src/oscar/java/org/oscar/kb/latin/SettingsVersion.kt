// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.checkVersionUpgrade
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.utils.prefs

/**
 * HeliBoard decides by its version number which upgrades the saved settings need. Oscar has its own, much lower numbers
 * on Play, so AppUpgrade.kt uses this class in place of BuildConfig.
 */
object SettingsVersion {
    const val VERSION_CODE = BuildConfig.HELIBOARD_VERSION_CODE

    /** Oscar up to version 14 saved its own number, with settings as in this HeliBoard version. */
    private const val HELIBOARD_VERSION_OF_OLD_OSCAR = 2201
    private const val FIRST_HELIBOARD_VERSION = 1000

    private val LANGUAGES = listOf(Settings.PREF_ENABLED_SUBTYPES, Settings.PREF_SELECTED_SUBTYPE, Settings.PREF_ADDITIONAL_SUBTYPES)
    private const val SET_ASIDE = "oscar_old_"

    private fun isFromOldOscar(prefs: SharedPreferences) =
        prefs.getInt(Settings.PREF_VERSION_CODE, 0) in 1 until FIRST_HELIBOARD_VERSION

    /**
     * At its start HeliBoard reads the languages before it upgrades them, and forgets the ones it doesn't understand.
     * Keeps old ones away from it until [prepare].
     */
    fun setOldLanguagesAside(context: Context) {
        val prefs = context.prefs()
        if (!isFromOldOscar(prefs)) return
        prefs.edit {
            LANGUAGES.forEach { key ->
                val value = prefs.getString(key, null) ?: return@forEach
                putString(SET_ASIDE + key, value).remove(key)
            }
        }
    }

    /** HeliBoard upgrades a little later itself, but at the same time removes layouts it does not find in the new place. */
    fun upgradeOldLanguages(context: Context) {
        if (isFromOldOscar(context.prefs())) checkVersionUpgrade(context)
    }

    /** Runs before HeliBoard looks at the number, also for settings restored from an old backup. */
    fun prepare(context: Context) {
        val prefs = context.prefs()
        if (!isFromOldOscar(prefs)) return
        prefs.edit {
            LANGUAGES.forEach { key ->
                val value = prefs.getString(SET_ASIDE + key, null) ?: prefs.getString(key, null) ?: return@forEach
                remove(SET_ASIDE + key)
                putString(key, value.replace(OLD_BENGALI, ":bengali_inscript")) // the only layout that got a new name
            }
            putInt(Settings.PREF_VERSION_CODE, HELIBOARD_VERSION_OF_OLD_OSCAR)
        }
        // old versions unpacked a swipe library that is no longer used
        context.filesDir.listFiles { file -> file.name.startsWith("libjni_latinimegoogle") }?.forEach { it.delete() }
    }

    private val OLD_BENGALI = ":bengali(?=[:;]|$)".toRegex()
}
