package com.mobiinfer.demo

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class AboutActivity : AppCompatActivity() {
    private val localeSync = LocaleSyncDelegate()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        localeSync.onCreate(this)
        setContentView(R.layout.activity_about)

        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }

        val info = runCatching { packageManager.getPackageInfo(packageName, 0) }.getOrNull()
        if (info != null) {
            val code = if (android.os.Build.VERSION.SDK_INT >= 28) {
                info.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
            findViewById<TextView>(R.id.tv_about_version).text =
                getString(
                    R.string.about_version,
                    info.versionName.orEmpty(),
                    code,
                ) + " · " + getString(R.string.about_mobiinfer_version)
        }

        findViewById<TextView>(R.id.tv_about_user_link).setOnClickListener {
            openUrl("https://github.com/sinmyz")
        }
        findViewById<TextView>(R.id.tv_about_upstream_link).setOnClickListener {
            openUrl("https://github.com/IPADS-SAI/Mobiinfer-Android")
        }
        findViewById<TextView>(R.id.tv_about_license).setOnClickListener {
            showLicenseDialog("licenses/app-license.txt", getString(R.string.about_license))
        }
        findViewById<TextView>(R.id.tv_about_third_party).setOnClickListener {
            showLicenseDialog("licenses/third-party-notices.md", getString(R.string.about_third_party))
        }
    }

    override fun onResume() {
        super.onResume()
        if (localeSync.syncOnResume(this)) return
    }

    private fun showLicenseDialog(assetPath: String, title: String) {
        val licenseText = runCatching {
            assets.open(assetPath).bufferedReader().use { it.readText() }
        }.getOrElse { getString(R.string.about_license) }
        val textView = TextView(this).apply {
            text = licenseText
            setTextIsSelectable(true)
            textSize = 12.5f
            setPadding(
                (20 * resources.displayMetrics.density).toInt(),
                (12 * resources.displayMetrics.density).toInt(),
                (20 * resources.displayMetrics.density).toInt(),
                (12 * resources.displayMetrics.density).toInt(),
            )
        }
        val scroll = ScrollView(this).apply { addView(textView) }
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setView(scroll)
            .setPositiveButton(R.string.license_dialog_ok, null)
            .show()
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, url, Toast.LENGTH_LONG).show()
        }
    }
}
