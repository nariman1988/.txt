package com.immortalmgs.txtvault2

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Confirmation prompt for a login captured by
 * [TxtAutofillService.onSaveRequest] after a login form was
 * submitted in another app or browser.
 *
 * The system launches this activity (via the IntentSender handed
 * to SaveCallback.onSuccess) right where the form was filled, so
 * the user decides in context. Only an explicit "Save to .txt"
 * queues the login — encrypted, via [AutofillStore] — for import
 * into the vault the next time .txt is unlocked; deleting the
 * pending queue happens on import or when autofill is turned off.
 */
class SaveAutofillActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val domain = intent.getStringExtra(EXTRA_DOMAIN) ?: ""
        val username = intent.getStringExtra(EXTRA_USERNAME) ?: ""
        val password = intent.getStringExtra(EXTRA_PASSWORD) ?: ""

        val density = resources.displayMetrics.density
        fun dp(value: Int) = (value * density).toInt()
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(20), dp(24), dp(20))
        }
        val title = TextView(this).apply {
            text = if (domain.isNotEmpty()) "Save login for $domain" else "Save this login to .txt?"
            textSize = 20f
        }
        layout.addView(title)
        val details = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(12), 0, dp(16))
            text = listOf(
                if (domain.isNotEmpty()) "Website: $domain" else "",
                if (username.isNotEmpty()) "Username: $username" else "",
                "Password: ••••••••",
            ).filter { it.isNotEmpty() }.joinToString("\n")
        }
        layout.addView(details)
        val saveButton = Button(this).apply {
            text = "Save to .txt"
            setOnClickListener {
                queuePending(domain, username, password)
                finish()
            }
        }
        layout.addView(saveButton)
        val cancelButton = Button(this).apply {
            text = "Not now"
            setOnClickListener {
                AutofillStore.appendLog(
                    this@SaveAutofillActivity,
                    "save declined domain=${domain.ifEmpty { "-" }}",
                )
                finish()
            }
        }
        layout.addView(cancelButton)
        setContentView(layout)
    }

    private fun queuePending(domain: String, username: String, password: String) {
        try {
            val existing = AutofillStore.loadPending(this)
            val array = try {
                if (existing.isNullOrEmpty()) JSONArray() else JSONArray(existing)
            } catch (e: Exception) {
                JSONArray()
            }
            array.put(
                JSONObject().apply {
                    put("domain", domain)
                    put("username", username)
                    put("password", password)
                },
            )
            AutofillStore.savePending(this, array.toString())
            AutofillStore.appendLog(
                this,
                "save queued domain=${domain.ifEmpty { "-" }} " +
                    "user=${username.isNotEmpty()}",
            )
        } catch (e: Exception) {
            AutofillStore.appendLog(this, "save queue error: ${e.javaClass.simpleName}")
        }
    }

    companion object {
        const val EXTRA_DOMAIN = "txt.save.domain"
        const val EXTRA_USERNAME = "txt.save.username"
        const val EXTRA_PASSWORD = "txt.save.password"
        const val EXTRA_PACKAGE = "txt.save.package"
    }
}
