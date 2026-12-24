package com.therafsh.dboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast

/**
 * A keyboard cannot ask for a permission itself: this see-through activity asks for the microphone for voice typing and
 * goes away again. The keyboard starts listening when it comes back (see DboardService.onStartInputView).
 */
class MicPermissionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) finish()
        else if (savedInstanceState == null) requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) { finish(); return }
        val fa = intent.getStringExtra(LANG) == Lang.FA.code
        Toast.makeText(this, if (fa) R.string.voice_permission else R.string.voice_permission_en, Toast.LENGTH_LONG).show()
        // denied for good: the system no longer asks, so the only way left is the app's settings page
        if (grantResults.isNotEmpty() && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
        finish()
    }

    companion object {
        /** the language being typed (a [Lang] code): the refusal notice is written in it */
        const val LANG = "lang"
    }
}
