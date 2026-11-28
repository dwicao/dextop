package com.dextop.browser.ui

import android.content.pm.PackageManager
import android.net.Uri
import android.text.InputType
import android.widget.EditText
import android.widget.LinearLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession

/**
 * Handles GeckoView JavaScript prompts, HTTP auth, file pickers, and Android/site permissions.
 */
class GeckoPromptHelper(private val activity: ComponentActivity) {

    private var pendingPermissionCallback: GeckoSession.PermissionDelegate.Callback? = null
    private var pendingFilePrompt: GeckoSession.PromptDelegate.FilePrompt? = null
    private var pendingFileResult: GeckoResult<GeckoSession.PromptDelegate.PromptResponse>? = null

    private val requestPermissionsLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { results ->
            val cb = pendingPermissionCallback
            pendingPermissionCallback = null
            if (cb != null) {
                if (results.values.all { it }) cb.grant() else cb.reject()
            }
        }

    private val openFileLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            val prompt = pendingFilePrompt
            val result = pendingFileResult
            pendingFilePrompt = null
            pendingFileResult = null
            if (prompt != null && result != null) {
                if (uri != null) {
                    result.complete(prompt.confirm(activity, uri))
                } else {
                    result.complete(prompt.dismiss())
                }
            }
        }

    private val openMultipleFilesLauncher: ActivityResultLauncher<Array<String>> =
        activity.registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            val prompt = pendingFilePrompt
            val result = pendingFileResult
            pendingFilePrompt = null
            pendingFileResult = null
            if (prompt != null && result != null) {
                if (uris.isNotEmpty()) {
                    result.complete(prompt.confirm(activity, uris.toTypedArray()))
                } else {
                    result.complete(prompt.dismiss())
                }
            }
        }

    fun attachToSession(session: GeckoSession) {
        session.promptDelegate = createPromptDelegate()
        session.permissionDelegate = createPermissionDelegate()
    }

    private fun createPromptDelegate(): GeckoSession.PromptDelegate =
        object : GeckoSession.PromptDelegate {
            private fun canShowDialog(): Boolean = !activity.isFinishing && !activity.isDestroyed

            override fun onAlertPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AlertPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                if (!canShowDialog()) {
                    res.complete(prompt.dismiss())
                    return res
                }
                MaterialAlertDialogBuilder(activity)
                    .setTitle(prompt.title ?: "Page Alert")
                    .setMessage(prompt.message.orEmpty())
                    .setPositiveButton("OK") { _, _ -> res.complete(prompt.dismiss()) }
                    .setOnCancelListener { res.complete(prompt.dismiss()) }
                    .show()
                return res
            }

            override fun onButtonPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ButtonPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                if (!canShowDialog()) {
                    res.complete(prompt.dismiss())
                    return res
                }
                MaterialAlertDialogBuilder(activity)
                    .setTitle(prompt.title ?: "Confirm")
                    .setMessage(prompt.message.orEmpty())
                    .setPositiveButton("OK") { _, _ ->
                        res.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.POSITIVE))
                    }
                    .setNegativeButton("Cancel") { _, _ ->
                        res.complete(prompt.confirm(GeckoSession.PromptDelegate.ButtonPrompt.Type.NEGATIVE))
                    }
                    .setOnCancelListener { res.complete(prompt.dismiss()) }
                    .show()
                return res
            }

            override fun onTextPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.TextPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                if (!canShowDialog()) {
                    res.complete(prompt.dismiss())
                    return res
                }
                val input = EditText(activity).apply {
                    setText(prompt.defaultValue.orEmpty())
                }
                val container = LinearLayout(activity).apply {
                    setPadding(48, 16, 48, 0)
                    addView(input)
                }
                MaterialAlertDialogBuilder(activity)
                    .setTitle(prompt.title ?: "Prompt")
                    .setMessage(prompt.message.orEmpty())
                    .setView(container)
                    .setPositiveButton("OK") { _, _ ->
                        res.complete(prompt.confirm(input.text.toString()))
                    }
                    .setNegativeButton("Cancel") { _, _ -> res.complete(prompt.dismiss()) }
                    .setOnCancelListener { res.complete(prompt.dismiss()) }
                    .show()
                return res
            }

            override fun onAuthPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.AuthPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                if (!canShowDialog()) {
                    res.complete(prompt.dismiss())
                    return res
                }
                val userField = EditText(activity).apply {
                    hint = "Username"
                    setText(prompt.authOptions.username.orEmpty())
                }
                val passField = EditText(activity).apply {
                    hint = "Password"
                    inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                }
                val container = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(48, 16, 48, 0)
                    if ((prompt.authOptions.flags and
                            GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) == 0
                    ) {
                        addView(userField)
                    }
                    addView(passField)
                }
                MaterialAlertDialogBuilder(activity)
                    .setTitle(prompt.title ?: "Authentication Required")
                    .setMessage(prompt.message.orEmpty())
                    .setView(container)
                    .setPositiveButton("Sign in") { _, _ ->
                        val pass = passField.text.toString()
                        val user = userField.text.toString()
                        val response =
                            if ((prompt.authOptions.flags and
                                    GeckoSession.PromptDelegate.AuthPrompt.AuthOptions.Flags.ONLY_PASSWORD) != 0
                            ) {
                                prompt.confirm(pass)
                            } else {
                                prompt.confirm(user, pass)
                            }
                        res.complete(response)
                    }
                    .setNegativeButton("Cancel") { _, _ -> res.complete(prompt.dismiss()) }
                    .setOnCancelListener { res.complete(prompt.dismiss()) }
                    .show()
                return res
            }

            override fun onChoicePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.ChoicePrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                if (!canShowDialog()) {
                    res.complete(prompt.dismiss())
                    return res
                }
                val items = prompt.choices
                val labels = items.map { it.label }.toTypedArray()
                if (prompt.type == GeckoSession.PromptDelegate.ChoicePrompt.Type.MULTIPLE) {
                    val checked = items.map { it.selected }.toBooleanArray()
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(prompt.title ?: "Select options")
                        .setMultiChoiceItems(labels, checked) { _, which, isChecked ->
                            checked[which] = isChecked
                        }
                        .setPositiveButton("OK") { _, _ ->
                            val selected = items.filterIndexed { idx, _ -> checked[idx] }.toTypedArray()
                            res.complete(prompt.confirm(selected))
                        }
                        .setNegativeButton("Cancel") { _, _ -> res.complete(prompt.dismiss()) }
                        .setOnCancelListener { res.complete(prompt.dismiss()) }
                        .show()
                } else {
                    val selectedIdx = items.indexOfFirst { it.selected }
                    MaterialAlertDialogBuilder(activity)
                        .setTitle(prompt.title ?: "Select")
                        .setSingleChoiceItems(labels, selectedIdx) { dialog, which ->
                            dialog.dismiss()
                            res.complete(prompt.confirm(items[which]))
                        }
                        .setNegativeButton("Cancel") { _, _ -> res.complete(prompt.dismiss()) }
                        .setOnCancelListener { res.complete(prompt.dismiss()) }
                        .show()
                }
                return res
            }

            override fun onBeforeUnloadPrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.BeforeUnloadPrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                if (!canShowDialog()) {
                    res.complete(prompt.confirm(AllowOrDeny.ALLOW))
                    return res
                }
                MaterialAlertDialogBuilder(activity)
                    .setTitle("Leave site?")
                    .setMessage("Changes you made may not be saved.")
                    .setPositiveButton("Leave") { _, _ -> res.complete(prompt.confirm(AllowOrDeny.ALLOW)) }
                    .setNegativeButton("Stay") { _, _ -> res.complete(prompt.confirm(AllowOrDeny.DENY)) }
                    .setOnCancelListener { res.complete(prompt.confirm(AllowOrDeny.DENY)) }
                    .show()
                return res
            }

            override fun onFilePrompt(
                session: GeckoSession,
                prompt: GeckoSession.PromptDelegate.FilePrompt
            ): GeckoResult<GeckoSession.PromptDelegate.PromptResponse> {
                val res = GeckoResult<GeckoSession.PromptDelegate.PromptResponse>()
                val prevPrompt = pendingFilePrompt
                val prevResult = pendingFileResult
                if (prevPrompt != null && prevResult != null) {
                    runCatching { prevResult.complete(prevPrompt.dismiss()) }
                }
                if (!canShowDialog()) {
                    res.complete(prompt.dismiss())
                    return res
                }
                pendingFilePrompt = prompt
                pendingFileResult = res
                val mimeTypes = prompt.mimeTypes?.takeIf { it.isNotEmpty() } ?: arrayOf("*/*")
                runCatching {
                    if (prompt.type == GeckoSession.PromptDelegate.FilePrompt.Type.MULTIPLE) {
                        openMultipleFilesLauncher.launch(mimeTypes)
                    } else {
                        openFileLauncher.launch(mimeTypes)
                    }
                }.onFailure {
                    pendingFilePrompt = null
                    pendingFileResult = null
                    res.complete(prompt.dismiss())
                }
                return res
            }
        }

    private fun createPermissionDelegate(): GeckoSession.PermissionDelegate =
        object : GeckoSession.PermissionDelegate {
            override fun onAndroidPermissionsRequest(
                session: GeckoSession,
                permissions: Array<out String>?,
                callback: GeckoSession.PermissionDelegate.Callback
            ) {
                val perms = permissions?.filter {
                    ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED
                } ?: emptyList()

                if (perms.isEmpty()) {
                    callback.grant()
                    return
                }
                pendingPermissionCallback?.reject()
                pendingPermissionCallback = callback
                requestPermissionsLauncher.launch(perms.toTypedArray())
            }

            override fun onContentPermissionRequest(
                session: GeckoSession,
                perm: GeckoSession.PermissionDelegate.ContentPermission
            ): GeckoResult<Int> {
                if (perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE ||
                    perm.permission == GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE
                ) {
                    return GeckoResult.fromValue(
                        GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
                    )
                }

                val label = when (perm.permission) {
                    GeckoSession.PermissionDelegate.PERMISSION_GEOLOCATION -> "access your location"
                    GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> "show notifications"
                    GeckoSession.PermissionDelegate.PERMISSION_PERSISTENT_STORAGE -> "store persistent data"
                    GeckoSession.PermissionDelegate.PERMISSION_XR -> "use XR devices"
                    else -> "access restricted site permissions"
                }

                val result = GeckoResult<Int>()
                if (activity.isFinishing || activity.isDestroyed) {
                    result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                    return result
                }
                MaterialAlertDialogBuilder(activity)
                    .setTitle("Site Permission")
                    .setMessage("${perm.uri} wants to $label.")
                    .setPositiveButton("Allow") { _, _ ->
                        result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
                    }
                    .setNegativeButton("Block") { _, _ ->
                        result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                    }
                    .setOnCancelListener {
                        result.complete(GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY)
                    }
                    .show()
                return result
            }
        }
}
