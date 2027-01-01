// SPDX-License-Identifier: GPL-3.0-only
package org.oscar.kb

import android.util.Log

/** Writes an error that the user did not see as a crash to the phone's log. Google Play reports the crashes. */
fun reportError(e: Exception) {
    Log.e("Oscar", "error", e)
}
