// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb.latin.setup

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.MenuItem
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.GravityCompat
import androidx.core.view.isInvisible
import androidx.core.view.isVisible
import androidx.drawerlayout.widget.DrawerLayout
import com.google.android.material.navigation.NavigationView
import helium314.keyboard.latin.BuildConfig
import helium314.keyboard.latin.R

/** The home screen: a place to try the keyboard, and a menu. */
class HomeActivity : OscarActivity() {
    private val drawer by lazy { findViewById<DrawerLayout>(R.id.oscar_screen) }
    private val tryField by lazy { findViewById<EditText>(R.id.et_openOscar) }

    // has to be created before the activity starts
    private val askForMicrophone = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    private val back = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            if (drawer.isDrawerOpen(GravityCompat.START)) drawer.closeDrawer(GravityCompat.START)
            else showTryField(false)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        showScreen(R.layout.oscar_home)
        onBackPressedDispatcher.addCallback(this, back)
        drawer.addDrawerListener(object : DrawerLayout.SimpleDrawerListener() {
            override fun onDrawerOpened(drawerView: View) = updateBack()
            override fun onDrawerClosed(drawerView: View) = updateBack()
        })
        onClick(R.id.iv_navDrawer) { drawer.openDrawer(GravityCompat.START) }
        val menu = findViewById<NavigationView>(R.id.navigation_view)
        menu.setNavigationItemSelectedListener(::onMenuItem)
        menu.getHeaderView(0).findViewById<View>(R.id.iv_back).setOnClickListener { drawer.closeDrawer(GravityCompat.START) }
        onClick(R.id.iv_oscar) {
            showTryField(true)
            tryField.requestFocus()
            inputMethodManager.showSoftInput(tryField, InputMethodManager.SHOW_IMPLICIT)
        }
        if (savedInstanceState == null
            && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED)
            askForMicrophone.launch(Manifest.permission.RECORD_AUDIO)
    }

    private fun showTryField(show: Boolean) {
        tryField.isVisible = show
        findViewById<View>(R.id.iv_oscar).isVisible = !show
        findViewById<View>(R.id.tv_enableKeyboard).isInvisible = show
        updateBack()
    }

    private fun updateBack() {
        back.isEnabled = drawer.isDrawerOpen(GravityCompat.START) || tryField.isVisible
    }

    private fun onMenuItem(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.nav_terms_conditions -> openText(R.string.oscar_terms_title, R.string.oscar_terms_of_use)
            R.id.nav_privacy_policy -> openText(R.string.oscar_privacy_title, R.string.oscar_privacy_policy)
            R.id.prompt_message_id -> startActivity(Intent(this, PromptHistoryActivity::class.java))
            R.id.nav_recommended_us -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                .setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, "https://play.google.com/store/apps/details?id=${BuildConfig.APPLICATION_ID}"), null))
            R.id.nav_email_us -> try {
                startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:platforms@samyarth.org"
                    + "?subject=" + Uri.encode("Feedback on AI Oscar Keyboard")
                    + "&body=" + Uri.encode("Hi team,\n\nI have the following feedback:"))))
            } catch (_: ActivityNotFoundException) {
                Toast.makeText(this, R.string.oscar_no_email, Toast.LENGTH_SHORT).show()
            }
        }
        drawer.closeDrawer(GravityCompat.START)
        return true
    }

    private fun openText(title: Int, text: Int) = startActivity(Intent(this, TextActivity::class.java)
        .putExtra(TextActivity.EXTRA_TITLE, title).putExtra(TextActivity.EXTRA_TEXT, text))
}
