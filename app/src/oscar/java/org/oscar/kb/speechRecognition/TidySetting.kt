// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.speechRecognition

import android.content.Context
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs
import helium314.keyboard.settings.preferences.Preference

/** Whether [TidySpeech] is used for what people say. On at first. */
object TidySetting {
    private const val KEY = "oscar_tidy_speech"

    fun isOn(context: Context) = context.prefs().getBoolean(KEY, true)

    fun set(context: Context, on: Boolean) = context.prefs().edit { putBoolean(KEY, on) }
}

/** A line in HeliBoard's main settings screen. */
@Composable
fun TidyPreference() {
    val context = LocalContext.current
    var on by remember { mutableStateOf(TidySetting.isOn(context)) }
    fun switch(value: Boolean) {
        TidySetting.set(context, value)
        on = value
    }
    Preference(
        name = stringResource(R.string.oscar_tidy_switch),
        description = stringResource(R.string.oscar_tidy_switch_summary),
        onClick = { switch(!on) },
        icon = R.drawable.oscar_ic_mic
    ) { Switch(checked = on, onCheckedChange = ::switch) }
}
