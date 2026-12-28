package io.github.daisukikaffuchino.hoshimi.library

import android.content.Context
import android.net.Uri
import android.view.LayoutInflater
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import io.github.daisukikaffuchino.hoshimi.R
import io.github.daisukikaffuchino.hoshimi.data.db.dao.BookmarkDao
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkFolderEntity
import io.github.daisukikaffuchino.hoshimi.data.db.entity.BookmarkItemEntity
import io.github.daisukikaffuchino.hoshimi.databinding.DialogBookmarkEditorBinding
import io.github.daisukikaffuchino.hoshimi.ui.MaterialDialogInputs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/**
 * Unified bookmark create/edit dialog shared by [BookmarksFragment] and `ShellActivity`.
 * Supports flat folder selection, inline `+ 新建文件夹` creation with case-insensitive duplicate
 * checking, RFC 3986 URL canonical duplicate checking using [BookmarkUrlNormalizer], pin-to-home
 * toggling, and optional delete callback.
 */
object BookmarkEditorDialog {

    fun show(
        context: Context,
        layoutInflater: LayoutInflater,
        scope: CoroutineScope,
        bookmarkDao: BookmarkDao,
        existing: BookmarkItemEntity? = null,
        defaultTitle: String = "",
        defaultUrl: String = "",
        defaultFolderId: String? = null,
        defaultPinnedToHome: Boolean = false,
        titleRes: Int = if (existing == null) R.string.bookmark_dialog_add_title else R.string.bookmark_dialog_edit_title,
        isAlive: () -> Boolean = { true },
        resolveUrl: (String) -> String = { raw ->
            if (raw.contains("://")) raw else "https://$raw"
        },
        invalidUrlMessageRes: Int? = R.string.home_shortcut_invalid_url,
        savedToastRes: Int = if (existing == null) R.string.menu_bookmark_added else R.string.bookmark_updated_toast,
        onSaved: ((BookmarkItemEntity) -> Unit)? = null,
        onDelete: ((BookmarkItemEntity) -> Unit)? = null
    ) {
        scope.launch {
            val allFolders = withContext(Dispatchers.IO) {
                bookmarkDao.getAllFolders().sortedBy { it.title.lowercase() }
            }.toMutableList()
            if (!isAlive()) return@launch

            val editorBinding = DialogBookmarkEditorBinding.inflate(layoutInflater)
            var selectedFolderId: String? = existing?.folderId ?: defaultFolderId
            val rootLabel = context.getString(R.string.bookmarks_root_folder)

            fun updateFolderLabel() {
                editorBinding.bookmarkFolderText.text = allFolders
                    .firstOrNull { it.id == selectedFolderId }
                    ?.title
                    ?: rootLabel
            }

            editorBinding.bookmarkTitleInput.setText(existing?.title ?: defaultTitle)
            editorBinding.bookmarkUrlInput.setText(existing?.url ?: defaultUrl)
            editorBinding.bookmarkPinHomeCheckbox.isChecked = existing?.pinnedToHome ?: defaultPinnedToHome
            updateFolderLabel()

            editorBinding.bookmarkFolderRow.setOnClickListener {
                val labels = ArrayList<String>(allFolders.size + 2)
                labels += rootLabel
                allFolders.forEach { labels += it.title }
                labels += context.getString(R.string.bookmarks_add_folder)

                MaterialAlertDialogBuilder(context)
                    .setTitle(R.string.bookmark_dialog_choose_folder)
                    .setItems(labels.toTypedArray()) { _, which ->
                        when (which) {
                            0 -> {
                                selectedFolderId = null
                                updateFolderLabel()
                            }
                            labels.lastIndex -> {
                                val (folderField, folderInput) = MaterialDialogInputs.createField(
                                    context = context,
                                    hint = context.getString(R.string.bookmarks_folder_name_hint)
                                )
                                val wrap = MaterialDialogInputs.createContainer(context, folderField)
                                MaterialAlertDialogBuilder(context)
                                    .setTitle(R.string.bookmarks_add_folder)
                                    .setView(wrap)
                                    .setPositiveButton(android.R.string.ok) { _, _ ->
                                        val name = folderInput.text?.toString()?.trim().orEmpty()
                                        if (name.isEmpty()) return@setPositiveButton
                                        if (allFolders.any { it.title.trim().equals(name, ignoreCase = true) }) {
                                            Toast.makeText(
                                                context,
                                                R.string.bookmarks_folder_duplicate_toast,
                                                Toast.LENGTH_SHORT
                                            ).show()
                                            return@setPositiveButton
                                        }
                                        val now = System.currentTimeMillis()
                                        val newFolder = BookmarkFolderEntity(
                                            id = "fld-${UUID.randomUUID()}",
                                            title = name,
                                            parentFolderId = null,
                                            createdAt = now,
                                            lastUpdatedAt = now
                                        )
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                bookmarkDao.upsertFolder(newFolder)
                                            }
                                            if (!isAlive()) return@launch
                                            allFolders += newFolder
                                            selectedFolderId = newFolder.id
                                            updateFolderLabel()
                                        }
                                    }
                                    .setNegativeButton(android.R.string.cancel, null)
                                    .show()
                            }
                            else -> {
                                selectedFolderId = allFolders[which - 1].id
                                updateFolderLabel()
                            }
                        }
                    }
                    .show()
            }

            val builder = MaterialAlertDialogBuilder(context)
                .setTitle(titleRes)
                .setView(editorBinding.root)
                .setPositiveButton(android.R.string.ok) { _, _ ->
                    val rawUrl = editorBinding.bookmarkUrlInput.text?.toString()?.trim().orEmpty()
                    if (rawUrl.isEmpty()) {
                        if (invalidUrlMessageRes != null) {
                            Toast.makeText(context, invalidUrlMessageRes, Toast.LENGTH_SHORT).show()
                        }
                        return@setPositiveButton
                    }
                    val resolvedUrl = resolveUrl(rawUrl)
                    val rawTitle = editorBinding.bookmarkTitleInput.text?.toString()?.trim().orEmpty()
                    val finalTitle = rawTitle.ifBlank {
                        runCatching { Uri.parse(resolvedUrl).host }.getOrNull()
                            ?.takeIf { it.isNotBlank() }
                            ?: resolvedUrl
                    }
                    val pinned = editorBinding.bookmarkPinHomeCheckbox.isChecked
                    val now = System.currentTimeMillis()
                    scope.launch {
                        val duplicate = withContext(Dispatchers.IO) {
                            BookmarkUrlNormalizer.findExisting(
                                items = bookmarkDao.getAllItems(),
                                url = resolvedUrl,
                                excludeId = existing?.id
                            ) != null
                        }
                        if (duplicate) {
                            if (isAlive()) {
                                Toast.makeText(context, R.string.bookmark_duplicate_toast, Toast.LENGTH_SHORT).show()
                            }
                            return@launch
                        }
                        val record = withContext(Dispatchers.IO) {
                            val item = if (existing != null) {
                                existing.copy(
                                    title = finalTitle,
                                    url = resolvedUrl,
                                    folderId = selectedFolderId,
                                    lastUpdatedAt = now,
                                    pinnedToHome = pinned
                                )
                            } else {
                                BookmarkItemEntity(
                                    id = "bm-${UUID.randomUUID()}",
                                    url = resolvedUrl,
                                    title = finalTitle,
                                    folderId = selectedFolderId,
                                    ordering = bookmarkDao.countItems(),
                                    createdAt = now,
                                    lastUpdatedAt = now,
                                    pinnedToHome = pinned
                                )
                            }
                            bookmarkDao.upsertItem(item)
                            item
                        }
                        if (isAlive()) {
                            Toast.makeText(context, savedToastRes, Toast.LENGTH_SHORT).show()
                            onSaved?.invoke(record)
                        }
                    }
                }
                .setNegativeButton(android.R.string.cancel, null)

            if (existing != null && onDelete != null) {
                builder.setNeutralButton(R.string.bookmark_dialog_delete) { _, _ ->
                    onDelete(existing)
                }
            }

            val dialog = builder.show()
            if (existing != null && onDelete != null) {
                dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
                    ?.setTextColor(ContextCompat.getColor(context, R.color.md_theme_error))
            }
        }
    }
}
