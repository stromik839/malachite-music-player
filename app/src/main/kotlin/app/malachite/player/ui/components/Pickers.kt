package app.malachite.player.ui.components

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts

/*
 * The system's windows for choosing a file or a folder, asked to show the phone's own storage too.
 * Android 8 and 9 (and some phones after them) hide it until the user finds "Show internal storage"
 * in the window's menu: the window opens on an empty "Recent", and a folder on the phone cannot be
 * chosen at all. The extra is only a request – a window that does not know it ignores it.
 */
private fun Intent.withThePhonesStorage(): Intent = apply {
    putExtra("android.provider.extra.SHOW_ADVANCED", true) // Android 8 and newer
    putExtra("android.content.extra.SHOW_ADVANCED", true) // the older name of the same request
}

/** Choose a folder (a USB stick, the memory card, a folder on the phone). */
class PickFolder : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent = super.createIntent(context, input).withThePhonesStorage()
}

/** Choose where a new file of [mime] goes and under what name. */
class SaveFile(mime: String) : ActivityResultContracts.CreateDocument(mime) {
    override fun createIntent(context: Context, input: String): Intent = super.createIntent(context, input).withThePhonesStorage()
}

/** Choose one file of the given kinds. */
class OpenFile : ActivityResultContracts.OpenDocument() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).withThePhonesStorage()
}

/** Choose several files of the given kinds. */
class OpenFiles : ActivityResultContracts.OpenMultipleDocuments() {
    override fun createIntent(context: Context, input: Array<String>): Intent = super.createIntent(context, input).withThePhonesStorage()
}
