package org.oscar.kb.account

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import helium314.keyboard.latin.R

/** Opened by the link at the end of the sign-in page. Shows nothing itself. */
class SignInActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val link = intent?.data
        val ok = link != null && link.isHierarchical && OscarAccount.get(this)?.finishSignIn(link::getQueryParameter) == true
        Toast.makeText(this, if (ok) R.string.oscar_online_signed_in else R.string.oscar_online_sign_in_failed, Toast.LENGTH_LONG).show()
        startActivity(Intent(this, OnlineSettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }
}
