package com.immortalmgs.txtvault2

import android.app.assist.AssistStructure
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveRequest
import android.view.autofill.AutofillId
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import androidx.annotation.RequiresApi
import org.json.JSONArray
import java.util.Locale

/**
 * Android Autofill service for .txt (Android 8.0 / API 26+; the
 * manifest declares it, older phones simply never bind to it).
 *
 * When the user focuses a login form in another app or browser, the
 * system hands us the screen structure. We find the username and
 * password fields, then offer datasets from the keystore-encrypted
 * credential list synced by the web UI (see [AutofillStore]):
 * entries matching the asking site/app first, then every other
 * entry below so the user can still pick one. We never capture or
 * save credentials typed into other apps — the vault stays the
 * only source of truth.
 */
@RequiresApi(Build.VERSION_CODES.O)
class TxtAutofillService : AutofillService() {

    private data class Credential(
        val site: String,
        val host: String,
        val label: String,
        val username: String,
        val email: String,
        val password: String,
    )

    private enum class FieldKind { USERNAME, PASSWORD }

    private data class FoundField(val id: AutofillId, val kind: FieldKind)

    override fun onConnected() {
        AutofillStore.appendLog(this, "connected")
    }

    override fun onDisconnected() {
        AutofillStore.appendLog(this, "disconnected")
    }

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback,
    ) {
        try {
            val contexts = request.fillContexts
            if (contexts.isNullOrEmpty()) {
                AutofillStore.appendLog(this, "fill: no contexts")
                callback.onSuccess(null)
                return
            }
            val structure = contexts.last().structure
            val fields = mutableListOf<FoundField>()
            val domains = mutableListOf<String>()
            var targetPackage: String? = structure.activityComponent?.packageName
            for (i in 0 until structure.windowNodeCount) {
                val root = structure.getWindowNodeAt(i).rootViewNode ?: continue
                if (targetPackage == null) targetPackage = root.idPackage
                collect(root, fields, domains)
            }
            if (targetPackage == packageName) {
                // Never offer our own logins inside .txt itself; the
                // vault UI is already there. (This also keeps the
                // diagnostic log free of self-fill noise.)
                AutofillStore.appendLog(this, "fill pkg=self ignored")
                callback.onSuccess(null)
                return
            }
            val usernameField = fields.firstOrNull { it.kind == FieldKind.USERNAME }
            val passwordField = fields.firstOrNull { it.kind == FieldKind.PASSWORD }
            val domainSoFar = domains.firstOrNull()?.let { normalizeHost(it) } ?: "-"
            if (passwordField == null) {
                AutofillStore.appendLog(
                    this,
                    "fill pkg=$targetPackage domain=$domainSoFar NO password field " +
                        "(user=${usernameField != null}, fields=${fields.size})",
                )
                callback.onSuccess(null)
                return
            }
            val credentials = loadCredentials()
            if (credentials.isEmpty()) {
                AutofillStore.appendLog(
                    this,
                    "fill pkg=$targetPackage domain=$domainSoFar NO stored credentials",
                )
                callback.onSuccess(null)
                return
            }
            val domain = domains.firstOrNull()?.let { normalizeHost(it) }
            val appLabel = targetLabel(targetPackage)
            // Both: exact matches first, then everything else.
            val ordered = credentials.filter { isMatch(it, domain, appLabel) } +
                credentials.filterNot { isMatch(it, domain, appLabel) }

            val responseBuilder = FillResponse.Builder()
            var added = 0
            for (credential in ordered) {
                if (added >= MAX_DATASETS) break
                val dataset = Dataset.Builder()
                val username = credential.username.ifEmpty { credential.email }
                if (usernameField != null && username.isNotEmpty()) {
                    dataset.setValue(
                        usernameField.id,
                        AutofillValue.forText(username),
                        makePresentation(credential),
                    )
                }
                dataset.setValue(
                    passwordField.id,
                    AutofillValue.forText(credential.password),
                    makePresentation(credential),
                )
                responseBuilder.addDataset(dataset.build())
                added++
            }
            AutofillStore.appendLog(
                this,
                "fill pkg=$targetPackage domain=$domain user=${usernameField != null} " +
                    "creds=${credentials.size} offered=$added",
            )
            if (added == 0) callback.onSuccess(null) else callback.onSuccess(responseBuilder.build())
        } catch (e: Exception) {
            AutofillStore.appendLog(this, "fill error: ${e.javaClass.simpleName}")
            try {
                callback.onSuccess(null)
            } catch (ignored: Exception) {
            }
        }
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        // We do not save credentials typed into other apps; the vault
        // (edited inside .txt) is the only source of truth.
        callback.onSuccess()
    }

    // ---------------------------------------------------------------- parsing

    private fun collect(
        node: AssistStructure.ViewNode,
        fields: MutableList<FoundField>,
        domains: MutableList<String>,
    ) {
        val webDomain = node.webDomain
        if (!webDomain.isNullOrEmpty() && !domains.contains(webDomain)) {
            domains.add(webDomain)
        } else if (webDomain.isNullOrEmpty()) {
            // Compatibility mode (older Chrome and other browsers
            // without a native autofill structure) reports no web
            // domain; the browser's URL-bar node carries the page
            // address as its text instead. Best-effort: only used
            // for match ordering and the diagnostic log.
            val entry = node.idEntry ?: ""
            val text = node.text?.toString()?.trim() ?: ""
            if (text.isNotEmpty() && entry.contains("url", ignoreCase = true)) {
                val cleaned = text.removePrefix("https://").removePrefix("http://")
                if (cleaned.isNotEmpty() && !domains.contains(cleaned)) {
                    domains.add(cleaned)
                }
            }
        }
        // Deliberately no autofillType gate: browsers/WebViews often
        // report NONE (or no hints) for perfectly fillable inputs, so
        // a node with an autofill id is classified purely by its
        // hints/HTML attributes/id/hint text below.
        val autofillId = node.autofillId
        if (autofillId != null) {
            classify(node)?.let { fields.add(FoundField(autofillId, it)) }
        }
        for (i in 0 until node.childCount) {
            collect(node.getChildAt(i), fields, domains)
        }
    }

    private fun classify(node: AssistStructure.ViewNode): FieldKind? {
        val hints = node.autofillHints?.mapNotNull { it?.lowercase(Locale.US) } ?: emptyList()
        val attrs = mutableMapOf<String, String>()
        node.htmlInfo?.attributes?.forEach { attribute ->
            // Web attributes can arrive with a null name or value
            // (valueless attributes such as `required` on real-world
            // login forms) — treat those as empty instead of throwing.
            val keyName = (attribute.first ?: "").lowercase(Locale.US)
            val value = (attribute.second ?: "").lowercase(Locale.US)
            if (keyName.isNotEmpty()) attrs[keyName] = value
        }
        val type = attrs["type"] ?: ""
        val autocomplete = attrs["autocomplete"] ?: ""
        val nameId = listOf(
            attrs["name"] ?: "",
            attrs["id"] ?: "",
            node.idEntry ?: "",
            node.hint ?: "",
        ).joinToString(" ").lowercase(Locale.US)

        val isPassword = type == "password" ||
            hints.any { it.contains("password") } ||
            autocomplete.contains("password") ||
            nameId.contains("password") || nameId.contains("passwd") ||
            nameId.contains("pwd") || nameId.contains("pass")
        if (isPassword) return FieldKind.PASSWORD

        val isUsername = type == "email" || type == "tel" ||
            hints.any {
                it.contains("username") || it == "user" || it.contains("user") ||
                    it.contains("email") || it.contains("phone")
            } ||
            autocomplete.contains("username") || autocomplete.contains("email") ||
            autocomplete.contains("phone") || autocomplete.contains("tel") ||
            nameId.contains("user") || nameId.contains("login") ||
            nameId.contains("email") || nameId.contains("e-mail") || nameId.contains("phone")
        return if (isUsername) FieldKind.USERNAME else null
    }

    // ------------------------------------------------------------- credentials

    private fun loadCredentials(): List<Credential> {
        val json = AutofillStore.load(this) ?: return emptyList()
        return try {
            val array = JSONArray(json)
            (0 until array.length()).mapNotNull { index ->
                val item = array.optJSONObject(index) ?: return@mapNotNull null
                val credential = Credential(
                    site = item.optString("site"),
                    host = normalizeHost(item.optString("host")),
                    label = item.optString("label"),
                    username = item.optString("username"),
                    email = item.optString("email"),
                    password = item.optString("password"),
                )
                if (credential.password.isEmpty()) null else credential
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun isMatch(credential: Credential, domain: String?, appLabel: String): Boolean {
        if (!domain.isNullOrEmpty() && credential.host.isNotEmpty()) {
            if (domain == credential.host ||
                domain.endsWith(".${credential.host}") ||
                credential.host.endsWith(".$domain")
            ) {
                return true
            }
        }
        if (appLabel.isNotEmpty()) {
            val label = appLabel.trim().lowercase(Locale.US)
            val site = credential.site.trim().lowercase(Locale.US)
            if (label.length > 2 && site.isNotEmpty() &&
                (site == label || label.contains(site) || site.contains(label))
            ) {
                return true
            }
        }
        return false
    }

    private fun normalizeHost(host: String): String {
        val cleaned = host.trim().lowercase(Locale.US)
            .substringBefore("/")
            .substringBefore(":")
        return if (cleaned.startsWith("www.")) cleaned.substring(4) else cleaned
    }

    private fun targetLabel(packageName: String?): String {
        if (packageName.isNullOrEmpty()) return ""
        return try {
            val info = packageManager.getApplicationInfo(packageName, 0)
            packageManager.getApplicationLabel(info)?.toString() ?: ""
        } catch (e: Exception) {
            ""
        }
    }

    private fun makePresentation(credential: Credential): RemoteViews {
        val title = credential.site.ifBlank { credential.label }
            .ifBlank { credential.host }
            .ifBlank { "Login" }
        val subtitle = listOf(
            credential.username.ifEmpty { credential.email },
            credential.label,
            credential.host,
        ).filter { it.isNotBlank() }.distinct().joinToString(" • ")
        return RemoteViews(packageName, R.layout.autofill_dataset).apply {
            setTextViewText(R.id.autofill_title, title)
            setTextViewText(R.id.autofill_subtitle, subtitle)
        }
    }

    private companion object {
        const val MAX_DATASETS = 30
    }
}
