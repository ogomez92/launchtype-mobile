package com.oriolgomez.launchtype

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.documentfile.provider.DocumentFile
import com.oriolgomez.launchtype.ui.LaunchtypeScreen
import com.oriolgomez.launchtype.ui.LaunchtypeTheme
import com.oriolgomez.launchtype.vault.DocumentVaultFolder
import java.time.LocalDate

/**
 * The single screen. The activity does only what needs an activity: system
 * pickers, opening URLs, permissions, and telling the model when it is on
 * screen. Everything else is the model's.
 */
class MainActivity : ComponentActivity() {
    private val app: LaunchtypeApp get() = application as LaunchtypeApp
    private val model: AppModel get() = app.model

    private val requestNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        model.requestSearchFocus()
    }

    private val pickBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val stream = contentResolver.openInputStream(uri)
            if (stream == null) {
                model.backupErrorMessage = "The file could not be read."
            } else {
                model.importBackup(stream)
            }
        }
        model.requestSearchFocus()
    }

    private val createBackup = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            val stream = contentResolver.openOutputStream(uri)
            if (stream == null) {
                model.backupErrorMessage = "The backup could not be created."
            } else {
                model.exportBackup(stream)
            }
        }
        model.requestSearchFocus()
    }

    // The vault travels as a folder (`vault.meta` plus one file per entry),
    // so this picks the folder itself rather than an archive.
    private val pickVaultFolder = registerForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            val tree = DocumentFile.fromTreeUri(this, uri)
            if (tree == null) {
                model.vaultErrorMessage = "That folder could not be opened."
            } else {
                model.importVault(DocumentVaultFolder(contentResolver, tree))
            }
        }
        model.requestSearchFocus()
    }

    // A file or folder entry's contents, saved where the user picks. A save
    // that fails partway leaves no half-written document behind.
    private val saveVaultFile = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { uri ->
        val request = model.pendingVaultSave
        model.pendingVaultSave = null
        if (uri != null && request != null) {
            val stream = contentResolver.openOutputStream(uri)
            val saved = stream != null && model.exportVaultFile(request, stream)
            if (!saved) {
                try {
                    DocumentsContract.deleteDocument(contentResolver, uri)
                } catch (error: Exception) {
                    // Nothing more can be done about it from here.
                }
            }
        }
        model.requestSearchFocus()
    }

    // The document a new file entry holds.
    private val pickVaultFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val draft = model.pendingVaultFileAdd
        model.pendingVaultFileAdd = null
        if (uri != null && draft != null) {
            var name = "file"
            var size: Long? = null
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(0)?.let { name = it }
                    if (!cursor.isNull(1)) size = cursor.getLong(1)
                }
            }
            val stream = contentResolver.openInputStream(uri)
            if (stream == null) {
                model.vaultErrorMessage = "The file could not be read."
            } else {
                model.addVaultFile(draft, name, stream, size)
            }
        }
        model.requestSearchFocus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        app.announcer.view = window.decorView
        app.scheduler.permissionRequester = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        if (savedInstanceState == null) {
            model.appOpened()
        }
        setContent {
            LaunchtypeTheme {
                LaunchtypeScreen(
                    model = model,
                    onOpenUrl = ::openUrl,
                    onExportBackup = { createBackup.launch("Launchtype-${LocalDate.now()}.zip") },
                    onImportBackup = {
                        pickBackup.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
                    },
                    onImportVault = { pickVaultFolder.launch(null) },
                    onSaveVaultFile = { saveVaultFile.launch(it) },
                    onPickVaultFile = { pickVaultFile.launch(arrayOf("*/*")) },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        app.isInForeground = true
    }

    override fun onResume() {
        super.onResume()
        // The idle sweep may have been throttled while the app was off
        // screen, so the vault's deadline is applied again the moment it can
        // matter.
        model.sceneBecameActive()
    }

    override fun onStop() {
        app.isInForeground = false
        super.onStop()
    }

    override fun onDestroy() {
        if (app.announcer.view === window.decorView) {
            app.announcer.view = null
        }
        super.onDestroy()
    }

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (error: ActivityNotFoundException) {
            model.reportOpenFailure(url)
        } catch (error: SecurityException) {
            model.reportOpenFailure(url)
        }
    }
}
