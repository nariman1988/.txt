package com.immortalmgs.txtvault2

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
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
 * entry below so the user can still pick one. When a login form is
 * submitted in another app/browser, onSaveRequest asks the user
 * (via SaveAutofillActivity) whether to keep the new login; only
 * on an explicit yes is it queued (encrypted) for import into the
 * vault the next time .txt is unlocked.
 */
@RequiresApi(Build.VERSION_CODES.O)
class TxtAutofillService : AutofillService() {

    private data class Credential(
        val site: String,
        val host: String,
        val label: String,
        val username: String,
        val email: String,
        val phone: String,
        val password: String,
    )

    private enum class FieldKind { USERNAME, PASSWORD }

    private data class FoundField(
        val id: AutofillId,
        val kind: FieldKind,
        val strong: Boolean,
        val value: String,
        val descriptor: String,
    )

    private data class Classification(
        val kind: FieldKind,
        val strong: Boolean,
        val descriptor: String,
    )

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
            val fillable = mutableListOf<String>()
            var targetPackage: String? = structure.activityComponent?.packageName
            for (i in 0 until structure.windowNodeCount) {
                val root = structure.getWindowNodeAt(i).rootViewNode ?: continue
                if (targetPackage == null) targetPackage = root.idPackage
                collect(root, fields, domains, fillable)
            }
            if (targetPackage == packageName) {
                // Never offer our own logins inside .txt itself; the
                // vault UI is already there. (This also keeps the
                // diagnostic log free of self-fill noise.)
                AutofillStore.appendLog(this, "fill pkg=self ignored")
                callback.onSuccess(null)
                return
            }
            val usernameField = pickField(fields, FieldKind.USERNAME)
            val passwordField = pickField(fields, FieldKind.PASSWORD)
            val domainSoFar = domains.firstOrNull()?.let { normalizeHost(it) } ?: "-"
            if (passwordField == null) {
                AutofillStore.appendLog(
                    this,
                    "fill pkg=$targetPackage domain=$domainSoFar NO password field " +
                        "(user=${usernameField != null}, fields=${fields.size})",
                )
                if (fields.isNotEmpty()) {
                    AutofillStore.appendLog(
                        this,
                        "classified: " + fields.joinToString(" | ") { it.descriptor },
                    )
                }
                if (fillable.isNotEmpty()) {
                    AutofillStore.appendLog(
                        this,
                        "fillable: " + fillable.joinToString(" | ").take(1200),
                    )
                }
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
            // Ask to save when a login is submitted on this form.
            // FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE matters on the web,
            // where the autofill context is not always committed at
            // submit time.
            val usernameFields = fieldsToFill(fields, FieldKind.USERNAME)
            val passwordFields = fieldsToFill(fields, FieldKind.PASSWORD)
            val triggerIds = mutableListOf<AutofillId>()
            triggerIds.addAll(usernameFields.map { it.id })
            triggerIds.addAll(passwordFields.map { it.id })
            val saveInfo = SaveInfo.Builder(
                SaveInfo.SAVE_DATA_TYPE_PASSWORD,
                triggerIds.toTypedArray(),
            )
                .setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
                .build()
            responseBuilder.setSaveInfo(saveInfo)
            AutofillStore.appendLog(
                this,
                "picked U[${usernameField?.descriptor ?: "-"}] " +
                    "P[${passwordField.descriptor}]",
            )
            if (fillable.isNotEmpty()) {
                AutofillStore.appendLog(
                    this,
                    "fillable: " + fillable.joinToString(" | ").take(1200),
                )
            }
            var added = 0
            for (credential in ordered) {
                if (added >= MAX_DATASETS) break
                // One dataset variant per identity value the user
                // stored for this login (username / email / phone):
                // the service decides WHERE the password goes, the
                // user picks WHICH identity fills the other field —
                // e.g. the email variant on a site that wants an
                // email, the username variant elsewhere. Every
                // variant carries the same password.
                val identities = identityValues(credential)
                val variants = if (identities.isEmpty()) listOf("") else identities
                for (identity in variants) {
                    if (added >= MAX_DATASETS) break
                    val dataset = Dataset.Builder()
                    val presentation = makePresentation(credential, identity)
                    // Fill EVERY strongly-marked field of each kind (e.g.
                    // password + confirm-password, or a duplicated tree):
                    // sending the value to only the first classified field
                    // can miss the real input entirely when another
                    // password-like node comes first in Chrome's tree.
                    if (identity.isNotEmpty()) {
                        usernameFields.forEach { field ->
                            dataset.setValue(
                                field.id,
                                AutofillValue.forText(identity),
                                presentation,
                            )
                        }
                    }
                    passwordFields.forEach { field ->
                        dataset.setValue(
                            field.id,
                            AutofillValue.forText(credential.password),
                            presentation,
                        )
                    }
                    responseBuilder.addDataset(dataset.build())
                    added++
                }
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
        try {
            val contexts = request.fillContexts
            if (contexts.isNullOrEmpty()) {
                callback.onSuccess()
                return
            }
            val structure = contexts.last().structure
            val fields = mutableListOf<FoundField>()
            val domains = mutableListOf<String>()
            var targetPackage: String? = structure.activityComponent?.packageName
            for (i in 0 until structure.windowNodeCount) {
                val root = structure.getWindowNodeAt(i).rootViewNode ?: continue
                if (targetPackage == null) targetPackage = root.idPackage
                collect(root, fields, domains, mutableListOf())
            }
            if (targetPackage == null || targetPackage == packageName) {
                callback.onSuccess()
                return
            }
            val usernameValue = fieldValue(fields, FieldKind.USERNAME)
            val passwordValue = fieldValue(fields, FieldKind.PASSWORD)
            val domain = domains.firstOrNull()?.let { normalizeHost(it) } ?: ""
            if (passwordValue.isEmpty()) {
                AutofillStore.appendLog(
                    this,
                    "save ignored pkg=$targetPackage domain=${domain.ifEmpty { "-" }} " +
                        "no password value (userLen=${usernameValue.length})",
                )
                callback.onSuccess()
                return
            }
            AutofillStore.appendLog(
                this,
                "save prompt domain=${domain.ifEmpty { "-" }} " +
                    "user=${usernameValue.isNotEmpty()} passLen=${passwordValue.length}",
            )
            // The system launches this confirmation activity; the
            // user decides there, and only an explicit Save queues
            // the login (encrypted) for import into the vault.
            val intent = Intent(this, SaveAutofillActivity::class.java).apply {
                putExtra(SaveAutofillActivity.EXTRA_DOMAIN, domain)
                putExtra(SaveAutofillActivity.EXTRA_USERNAME, usernameValue)
                putExtra(SaveAutofillActivity.EXTRA_PASSWORD, passwordValue)
                putExtra(SaveAutofillActivity.EXTRA_PACKAGE, targetPackage ?: "")
            }
            val pendingIntent = PendingIntent.getActivity(
                this,
                SAVE_REQUEST_CODE,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            callback.onSuccess(pendingIntent.intentSender)
        } catch (e: Exception) {
            AutofillStore.appendLog(this, "save error: ${e.javaClass.simpleName}")
            try {
                callback.onSuccess()
            } catch (ignored: Exception) {
            }
        }
    }

    private fun pickField(fields: List<FoundField>, kind: FieldKind): FoundField? =
        fields.firstOrNull { it.kind == kind && it.strong }
            ?: fields.firstOrNull { it.kind == kind }

    /** Fields a dataset should fill for [kind]: every strong match,
     *  or just the first weak one when nothing strong exists. */
    private fun fieldsToFill(fields: List<FoundField>, kind: FieldKind): List<FoundField> {
        val strong = fields.filter { it.kind == kind && it.strong }
        return if (strong.isNotEmpty()) {
            strong
        } else {
            fields.filter { it.kind == kind }.take(1)
        }
    }

    private fun fieldValue(fields: List<FoundField>, kind: FieldKind): String {
        val ordered = fields.filter { it.kind == kind && it.strong } +
            fields.filter { it.kind == kind && !it.strong }
        return ordered.firstOrNull { it.value.isNotEmpty() }?.value ?: ""
    }

    // ---------------------------------------------------------------- parsing

    private fun collect(
        node: AssistStructure.ViewNode,
        fields: MutableList<FoundField>,
        domains: MutableList<String>,
        fillable: MutableList<String>,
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
            val classification = classify(node)
            fillable.add(classification?.descriptor ?: describeNode(node))
            classification?.let {
                fields.add(
                    FoundField(
                        id = autofillId,
                        kind = it.kind,
                        strong = it.strong,
                        value = node.text?.toString() ?: "",
                        descriptor = it.descriptor,
                    ),
                )
            }
        }
        for (i in 0 until node.childCount) {
            collect(node.getChildAt(i), fields, domains, fillable)
        }
    }

    /** Metadata-only descriptor for a fillable node we could not
     *  classify (never its value), for the diagnostic log. */
    private fun describeNode(node: AssistStructure.ViewNode): String {
        val hints = node.autofillHints?.mapNotNull { it?.lowercase(Locale.US) } ?: emptyList()
        val attrs = mutableMapOf<String, String>()
        node.htmlInfo?.attributes?.forEach { attribute ->
            val keyName = (attribute.first ?: "").lowercase(Locale.US)
            if (keyName == "type" || keyName == "name" || keyName == "id" ||
                keyName == "autocomplete"
            ) {
                attrs[keyName] = (attribute.second ?: "").lowercase(Locale.US)
            }
        }
        val descriptor = listOf(
            "hints=${hints.joinToString(",")}",
            if ((attrs["type"] ?: "").isNotEmpty()) "type=${attrs["type"]}" else "",
            if ((attrs["autocomplete"] ?: "").isNotEmpty()) "ac=${attrs["autocomplete"]}" else "",
            if ((attrs["name"] ?: "").isNotEmpty()) "name=${attrs["name"]}" else "",
            if ((attrs["id"] ?: "").isNotEmpty()) "idattr=${attrs["id"]}" else "",
            if ((node.idEntry ?: "").isNotEmpty()) "entry=${node.idEntry}" else "",
            if ((node.hint ?: "").isNotEmpty()) "hint=${node.hint}" else "",
            if ((node.className ?: "").isNotEmpty()) "cls=${node.className}" else "",
        ).filter { it.isNotEmpty() }.joinToString(" ")
            .replace(Regex("[\\r\\n]+"), " ")
            .take(140)
        return "?$descriptor"
    }

    private fun classify(node: AssistStructure.ViewNode): Classification? {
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

        // Strong signals (real input type, autofill hints,
        // autocomplete) beat weak keyword matches in name/id/hint
        // text: a look-alike field earlier in the tree must not win
        // over the actual password/username input.
        val strongPassword = type == "password" ||
            hints.any { it.contains("password") } ||
            autocomplete.contains("password")
        val weakPassword = nameId.contains("password") || nameId.contains("passwd") ||
            nameId.contains("pwd") || nameId.contains("pass")
        val strongUsername = type == "email" || type == "tel" ||
            hints.any {
                it.contains("username") || it == "user" || it.contains("user") ||
                    it.contains("email") || it.contains("phone")
            } ||
            autocomplete.contains("username") || autocomplete.contains("email") ||
            autocomplete.contains("phone") || autocomplete.contains("tel")
        val weakUsername = nameId.contains("user") || nameId.contains("login") ||
            nameId.contains("email") || nameId.contains("e-mail") || nameId.contains("phone")

        // Metadata-only descriptor for the diagnostic log (never the
        // field's value), e.g. to see which node was picked as the
        // password field when filling goes wrong on some site.
        val descriptor = listOf(
            "hints=${hints.joinToString(",")}",
            if (type.isNotEmpty()) "type=$type" else "",
            if (autocomplete.isNotEmpty()) "ac=$autocomplete" else "",
            if ((attrs["name"] ?: "").isNotEmpty()) "name=${attrs["name"]}" else "",
            if ((attrs["id"] ?: "").isNotEmpty()) "idattr=${attrs["id"]}" else "",
            if ((node.idEntry ?: "").isNotEmpty()) "entry=${node.idEntry}" else "",
            if ((node.hint ?: "").isNotEmpty()) "hint=${node.hint}" else "",
        ).filter { it.isNotEmpty() }.joinToString(" ")
            .replace(Regex("[\r\n]+"), " ")
            .take(140)

        return when {
            strongPassword -> Classification(FieldKind.PASSWORD, true, "P*$descriptor")
            weakPassword -> Classification(FieldKind.PASSWORD, false, "P~$descriptor")
            strongUsername -> Classification(FieldKind.USERNAME, true, "U*$descriptor")
            weakUsername -> Classification(FieldKind.USERNAME, false, "U~$descriptor")
            else -> null
        }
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
                    phone = item.optString("phone"),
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

    /** Distinct identity values stored for a login, in picker order. */
    private fun identityValues(credential: Credential): List<String> =
        listOf(credential.username, credential.email, credential.phone)
            .filter { it.isNotEmpty() }
            .distinct()

    private fun makePresentation(credential: Credential, identity: String): RemoteViews {
        val title = credential.site.ifBlank { credential.label }
            .ifBlank { credential.host }
            .ifBlank { "Login" }
        val subtitle = listOf(
            identity.ifEmpty {
                credential.username.ifEmpty { credential.email.ifEmpty { credential.phone } }
            },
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
        const val SAVE_REQUEST_CODE = 1001
    }
}
