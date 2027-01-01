// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.account

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.BackButton
import helium314.keyboard.latin.utils.NextScreenIcon
import helium314.keyboard.latin.utils.Theme
import helium314.keyboard.settings.dialogs.ConfirmationDialog
import helium314.keyboard.settings.preferences.Preference
import java.text.NumberFormat

/** Opens [OnlineSettingsActivity]; a line in HeliBoard's main settings screen. */
@Composable
fun OnlinePreference() {
    val context = LocalContext.current
    Preference(
        name = stringResource(R.string.oscar_online_title),
        onClick = { context.startActivity(Intent(context, OnlineSettingsActivity::class.java)) },
        icon = R.drawable.oscar_ic_online
    ) { NextScreenIcon() }
}

/** Turns the optional online extra on and off, and shows the credits that are left for it. */
class OnlineSettingsActivity : ComponentActivity() {
    private val account by lazy { OscarAccount.get(this) }
    private var enabled by mutableStateOf(false)
    private var signedIn by mutableStateOf(false)
    private var email by mutableStateOf<String?>(null)
    private var credits by mutableStateOf("")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { Theme { Screen() } }
    }

    override fun onResume() {
        super.onResume()
        update()
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun Screen() {
        var askToSignIn by rememberSaveable { mutableStateOf(false) }
        fun switch(on: Boolean) {
            val account = account ?: return
            if (on && !account.isSignedIn) askToSignIn = true // turned on when the sign-in is done
            else account.isEnabled = on
            update()
        }
        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(title = { Text(stringResource(R.string.oscar_online_title)) }, navigationIcon = { BackButton(::finish) })
            }
        ) { padding ->
            Column(Modifier.verticalScroll(rememberScrollState()).padding(padding)) {
                Preference(
                    name = stringResource(R.string.oscar_online_switch),
                    description = stringResource(R.string.oscar_online_switch_summary),
                    onClick = { switch(!enabled) }
                ) { Switch(checked = enabled, onCheckedChange = ::switch) }
                if (signedIn) {
                    Preference(name = stringResource(R.string.oscar_online_credits), description = credits, onClick = ::updateCredits)
                    Preference(name = stringResource(R.string.oscar_online_sign_out), description = email, onClick = ::signOut)
                }
            }
        }
        if (askToSignIn)
            ConfirmationDialog(
                onDismissRequest = { askToSignIn = false },
                onConfirmed = ::openSignInPage,
                title = { Text(stringResource(R.string.oscar_online_consent_title)) },
                content = { Text(stringResource(R.string.oscar_online_consent)) },
                confirmButtonText = stringResource(R.string.oscar_online_sign_in)
            )
    }

    private fun update() {
        enabled = account?.isEnabled == true
        signedIn = account?.isSignedIn == true
        email = account?.email
        if (signedIn) updateCredits()
    }

    private fun updateCredits() {
        val account = account ?: return
        credits = getString(R.string.oscar_online_credits_loading)
        OscarAccount.inBackground({ account.usage() }) { usage ->
            if (account.isSignedIn) credits = describe(usage, this)
            else if (signedIn) update() // the session had ended
        }
    }

    private fun signOut() {
        val account = account ?: return
        OscarAccount.inBackground({ account.signOut() }) { update() }
    }

    private fun openSignInPage() {
        val account = account ?: return
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(account.startSignIn())))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.oscar_online_no_browser, Toast.LENGTH_LONG).show()
        }
    }
}

private fun describe(usage: OscarAccount.Usage?, context: Context): String {
    val limit = (usage ?: return context.getString(R.string.oscar_online_credits_unknown)).limit
        ?: return context.getString(R.string.oscar_online_credits_unlimited)
    val number = NumberFormat.getInstance()
    return context.getString(R.string.oscar_online_credits_left, number.format(usage.left), number.format(limit),
        number.format(usage.dictationsLeft))
}
