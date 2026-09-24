package app.taigaclient.android.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.taigaclient.android.TaigaApplication
import app.taigaclient.android.ui.Avatar
import app.taigaclient.android.ui.ColorDot
import app.taigaclient.android.ui.ErrorSnackbar
import app.taigaclient.android.ui.FullScreenError
import app.taigaclient.android.ui.FullScreenLoading
import app.taigaclient.android.ui.RefText
import app.taigaclient.android.ui.StatusPill
import app.taigaclient.android.ui.collect
import app.taigaclient.android.ui.formatPoints
import app.taigaclient.android.ui.relativeTime
import app.taigaclient.android.ui.rememberStore
import app.taigaclient.android.ui.shortDate
import app.taigaclient.feature.CustomField
import app.taigaclient.feature.ItemDetailStore
import app.taigaclient.feature.LoadState
import app.taigaclient.model.Attachment
import app.taigaclient.model.Epic
import app.taigaclient.model.HasDueDate
import app.taigaclient.model.HistoryEntry
import app.taigaclient.model.Issue
import app.taigaclient.model.ItemType
import app.taigaclient.model.Project
import app.taigaclient.model.Tag
import app.taigaclient.model.Task
import app.taigaclient.model.UserStory
import app.taigaclient.model.WorkItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

private data class Choice(val id: Long?, val label: String, val color: String? = null, val photo: String? = null, val isAvatar: Boolean = false)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemDetailScreen(
    app: TaigaApplication,
    projectId: Long,
    type: ItemType,
    itemId: Long,
    onBack: () -> Unit,
    onOpenItem: (ItemType, Long) -> Unit,
    onNewTask: (storyId: Long, milestoneId: Long?) -> Unit,
) {
    WithProject(app, projectId) { project, _ ->
        val store = rememberStore("item-${type.name}-$itemId") { ItemDetailStore(app.taiga.api(), project, type, itemId) }
        val state by store.collect()
        val snackbar = remember { SnackbarHostState() }
        val context = LocalContext.current
        val uriHandler = LocalUriHandler.current
        val scope = rememberCoroutineScope()

        var menu by remember { mutableStateOf(false) }
        var confirmDelete by remember { mutableStateOf(false) }
        var picker by remember { mutableStateOf<Pair<String, Pair<List<Choice>, (Long?) -> Unit>>?>(null) }
        var textEditor by remember { mutableStateOf<Triple<String, String, (String) -> Unit>?>(null) }
        var pickDueDate by remember { mutableStateOf(false) }
        var blockDialog by remember { mutableStateOf(false) }

        ErrorSnackbar(state.error.takeIf { state.item != null }, snackbar, store::dismissError)
        LaunchedEffect(state.deleted) { if (state.deleted) onBack() }

        val upload = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
            if (uri != null) scope.launch {
                val (name, bytes, mime) = withContext(Dispatchers.IO) {
                    val resolver = context.contentResolver
                    val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) c.getString(0) else null
                    } ?: "attachment"
                    Triple(name, resolver.openInputStream(uri)!!.use { it.readBytes() }, resolver.getType(uri) ?: "application/octet-stream")
                }
                store.uploadAttachment(name, bytes, mime)
            }
        }

        val item = state.item
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    title = { Text(item?.let { "${type.label} #${it.ref}" } ?: type.label) },
                    navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                    actions = {
                        if (item != null) {
                            IconButton(onClick = store::toggleWatch) {
                                Icon(if (item.isWatcher) Icons.Filled.Visibility else Icons.Outlined.VisibilityOff, if (item.isWatcher) "Stop watching" else "Watch")
                            }
                            if (type == ItemType.UserStory || type == ItemType.Issue || type == ItemType.Epic || type == ItemType.Task) {
                                IconButton(onClick = store::toggleVote) {
                                    Icon(if (item.isVoter) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "Vote (${item.totalVoters})")
                                }
                            }
                            Box {
                                IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "More") }
                                DropdownMenu(menu, { menu = false }) {
                                    val url = app.taiga.accounts.active?.instance?.itemWebUrl(project.slug, type.webSegment, item.ref)
                                    if (url != null) {
                                        DropdownMenuItem(text = { Text("Open in browser") }, onClick = { menu = false; uriHandler.openUri(url) })
                                        DropdownMenuItem(text = { Text("Share link") }, onClick = {
                                            menu = false
                                            context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url), null))
                                        })
                                    }
                                    if (store.canEdit) DropdownMenuItem(text = { Text("Attach file") }, onClick = { menu = false; upload.launch("*/*") })
                                    if (store.canDelete) DropdownMenuItem(text = { Text("Delete", color = MaterialTheme.colorScheme.error) }, onClick = { menu = false; confirmDelete = true })
                                }
                            }
                        }
                    },
                )
            },
            bottomBar = {
                if (item != null && store.canComment) CommentComposer(state.isSaving, store::addComment)
            },
        ) { padding ->
            when {
                item == null && state.load == LoadState.Failed -> Box(Modifier.padding(padding)) { FullScreenError(state.error ?: "Couldn't load this item.", store::refresh) }
                item == null -> Box(Modifier.padding(padding)) { FullScreenLoading() }
                else -> LazyColumn(Modifier.padding(padding).fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    if (state.isSaving) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }

                    // Subject
                    item {
                        Column(Modifier.padding(16.dp)) {
                            Text(
                                item.subject, style = MaterialTheme.typography.headlineSmall,
                                modifier = Modifier.clickable(enabled = store.canEdit) {
                                    textEditor = Triple("Subject", item.subject) { store.setSubject(it) }
                                },
                            )
                            if (item is Epic && item.userStoriesCounts != null && item.userStoriesCounts!!.total > 0) {
                                LinearProgressIndicator(progress = { item.userStoriesCounts!!.fraction.toFloat() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp))
                            }
                        }
                    }

                    if (item.isBlocked) {
                        item {
                            Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp), shape = MaterialTheme.shapes.medium) {
                                Column(Modifier.padding(12.dp)) {
                                    Text("Blocked", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                                    if (item.blockedNote.isNotBlank()) Text(item.blockedNote, color = MaterialTheme.colorScheme.onErrorContainer)
                                }
                            }
                        }
                    }

                    // Properties
                    item {
                        ElevatedCard(Modifier.fillMaxWidth().padding(16.dp)) {
                            Column(Modifier.padding(vertical = 4.dp)) {
                                val statuses = store.statuses
                                PropertyRow("Status", enabled = store.canEdit, onClick = {
                                    picker = "Status" to (statuses.map { Choice(it.id, it.name, it.color) } to { id -> id?.let(store::setStatus) })
                                }) { item.statusExtraInfo?.let { StatusPill(it.name, it.color) } ?: Text("–") }

                                PropertyRow("Assigned to", enabled = store.canEdit, onClick = {
                                    val members = listOf(Choice(null, "Unassigned")) + project.members.filter { it.isActive }.sortedBy { it.displayName.lowercase() }
                                        .map { Choice(it.id, it.displayName, photo = it.photo, isAvatar = true) }
                                    picker = "Assign to" to (members to { id -> store.setAssignee(id) })
                                }) {
                                    val assignee = item.assignedToExtraInfo
                                    if (assignee != null) Row(verticalAlignment = Alignment.CenterVertically) {
                                        Avatar(assignee.displayName, assignee.photo, 24.dp)
                                        Text(assignee.displayName, Modifier.padding(start = 8.dp))
                                    } else Text("Unassigned", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }

                                if (item is Issue) {
                                    ChoiceProperty("Type", project.issueTypes, item.type, store.canEdit) { picker = it.first to (it.second to { id -> id?.let(store::setIssueType) }) }
                                    ChoiceProperty("Priority", project.priorities, item.priority, store.canEdit) { picker = it.first to (it.second to { id -> id?.let(store::setPriority) }) }
                                    ChoiceProperty("Severity", project.severities, item.severity, store.canEdit) { picker = it.first to (it.second to { id -> id?.let(store::setSeverity) }) }
                                }

                                if (item is UserStory || item is Issue || item is Task) {
                                    val milestoneId = when (item) { is UserStory -> item.milestone; is Issue -> item.milestone; is Task -> item.milestone; else -> null }
                                    val name = project.milestones.firstOrNull { it.id == milestoneId }?.name ?: (item as? UserStory)?.milestoneName
                                    PropertyRow("Sprint", enabled = store.canEdit && item !is Task, onClick = {
                                        val open = listOf(Choice(null, "None (backlog)")) + project.milestones.filterNot { it.closed }.map { Choice(it.id, it.name) }
                                        picker = "Sprint" to (open to { id -> store.setMilestone(id) })
                                    }) { Text(name ?: "None") }
                                }

                                if (item is UserStory) {
                                    project.computableRoles.forEach { role ->
                                        val pointsId = item.points[role.id.toString()]
                                        val points = project.points.firstOrNull { it.id == pointsId }
                                        PropertyRow("${role.name} points", enabled = store.canEdit, onClick = {
                                            picker = "${role.name} points" to (project.points.sortedBy { it.order }.map { Choice(it.id, it.name) } to { id -> id?.let { store.setPoints(role.id, it) } })
                                        }) { Text(points?.name ?: "?") }
                                    }
                                    PropertyRow("Total points") { Text(formatPoints(item.totalPoints)) }
                                }

                                if (item is Task) {
                                    item.userStoryExtraInfo?.takeIf { it.id != 0L }?.let { us ->
                                        PropertyRow("User story", onClick = { onOpenItem(ItemType.UserStory, us.id) }) {
                                            Text("#${us.ref} ${us.subject}", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                }

                                if (item is HasDueDate) {
                                    PropertyRow("Due date", enabled = store.canEdit, onClick = { pickDueDate = true }) {
                                        if (item.dueDate != null) DueBadge(item) else Text("None", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }

                                PropertyRow("Blocked", enabled = store.canEdit, onClick = {
                                    if (item.isBlocked) store.setBlocked(false) else blockDialog = true
                                }) { Switch(item.isBlocked, null, enabled = store.canEdit) }

                                PropertyRow("Tags", enabled = store.canEdit, onClick = {
                                    textEditor = Triple("Tags (comma separated)", item.tags.joinToString(", ") { it.name }) { text ->
                                        val existing = item.tags.associateBy { it.name }
                                        store.setTags(text.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct().map { existing[it] ?: Tag(it) })
                                    }
                                }) {
                                    if (item.tags.isEmpty()) Text("None", color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    else FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) { item.tags.forEach { StatusPill(it.name, it.color) } }
                                }

                                item.ownerExtraInfo?.let { owner ->
                                    PropertyRow("Created") { Text("${owner.displayName} · ${relativeTime(item.createdDate)}", style = MaterialTheme.typography.bodyMedium) }
                                }
                            }
                        }
                    }

                    // Description
                    item {
                        SectionTitle("Description", action = if (store.canEdit) ({
                            textEditor = Triple("Description", item.description.orEmpty()) { store.setDescription(it) }
                        }) else null)
                        val html = when (item) { is UserStory -> item.descriptionHtml; is Task -> item.descriptionHtml; is Issue -> item.descriptionHtml; is Epic -> item.descriptionHtml; else -> null }
                        if (item.description.isNullOrBlank()) {
                            Text("No description", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        } else {
                            RichText(html, item.description.orEmpty())
                        }
                    }

                    // Custom fields
                    if (state.customFields.isNotEmpty()) {
                        item { SectionTitle("Custom fields") }
                        items(state.customFields, key = { "cf${it.attribute.id}" }) { field ->
                            CustomFieldRow(field, store.canEdit, onEdit = {
                                if (field.attribute.options.isNotEmpty()) {
                                    picker = field.attribute.name to (listOf(Choice(null, "None")) + field.attribute.options.mapIndexed { i, o -> Choice(i.toLong(), o) } to { idx ->
                                        store.setCustomField(field.attribute.id, idx?.let { field.attribute.options[it.toInt()] })
                                    })
                                } else {
                                    textEditor = Triple(field.attribute.name, field.value.orEmpty()) { store.setCustomField(field.attribute.id, it.ifBlank { null }) }
                                }
                            }, onToggle = { store.setCustomField(field.attribute.id, (!field.checked).toString()) })
                        }
                    }

                    // Children
                    if (type == ItemType.UserStory || type == ItemType.Epic) {
                        item {
                            SectionTitle(
                                if (type == ItemType.UserStory) "Tasks" else "User stories",
                                action = if (type == ItemType.UserStory && project.can("add_task")) ({ onNewTask(item.id, (item as UserStory).milestone) }) else null,
                                actionIcon = Icons.Filled.Add,
                            )
                        }
                        if (state.children.isEmpty()) item { Text("None yet", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        items(state.children, key = { "c${it.itemType}${it.id}" }) { child ->
                            WorkItemRow(child, project) { onOpenItem(child.itemType, child.id) }
                        }
                    }

                    // Attachments
                    if (state.attachments.isNotEmpty() || store.canEdit) {
                        item { SectionTitle("Attachments", action = if (store.canEdit) ({ upload.launch("*/*") }) else null, actionIcon = Icons.Filled.AttachFile) }
                        items(state.attachments, key = { "a${it.id}" }) { attachment ->
                            AttachmentRow(attachment, store.canEdit, onOpen = { attachment.url?.let(uriHandler::openUri) }, onDelete = { store.deleteAttachment(attachment) })
                        }
                    }

                    // Comments
                    item { SectionTitle("Comments (${state.comments.count { !it.isDeletedComment }})") }
                    if (state.comments.isEmpty()) item { Text("No comments yet", Modifier.padding(horizontal = 16.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(state.comments, key = { "m${it.id}" }) { entry ->
                        CommentRow(entry, canDelete = entry.user.pk == app.taiga.accounts.active?.userId || project.iAmAdmin, onDelete = { store.deleteComment(entry) })
                    }

                    // Activity
                    if (state.activity.isNotEmpty()) {
                        item { SectionTitle("Activity") }
                        items(state.activity.take(30), key = { "h${it.id}" }) { ActivityRow(it) }
                    }
                }
            }
        }

        picker?.let { (title, content) ->
            val (choices, onPick) = content
            ModalBottomSheet(onDismissRequest = { picker = null }) {
                Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                LazyColumn(Modifier.heightIn(max = 480.dp)) {
                    items(choices, key = { it.id ?: -1 }) { choice ->
                        ListItem(
                            leadingContent = when {
                                choice.isAvatar -> ({ Avatar(choice.label, choice.photo, 32.dp) })
                                choice.color != null -> ({ ColorDot(choice.color, 12.dp) })
                                else -> null
                            },
                            headlineContent = { Text(choice.label) },
                            modifier = Modifier.clickable { onPick(choice.id); picker = null },
                        )
                    }
                }
                Spacer(Modifier.navigationBarsPadding().height(16.dp))
            }
        }

        textEditor?.let { (title, initial, onSave) ->
            TextEditDialog(title, initial, multiline = title == "Description", onDismiss = { textEditor = null }) { onSave(it); textEditor = null }
        }

        if (pickDueDate) {
            val current = (state.item as? HasDueDate)?.dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
            val pickerState = rememberDatePickerState(initialSelectedDateMillis = current?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli())
            DatePickerDialog(
                onDismissRequest = { pickDueDate = false },
                confirmButton = {
                    TextButton(onClick = {
                        pickerState.selectedDateMillis?.let { store.setDueDate(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate().toString()) }
                        pickDueDate = false
                    }) { Text("Set") }
                },
                dismissButton = {
                    TextButton(onClick = { store.setDueDate(null); pickDueDate = false }) { Text("Clear") }
                },
            ) { DatePicker(pickerState) }
        }

        if (blockDialog) {
            TextEditDialog("Why is it blocked?", "", multiline = false, confirm = "Block", onDismiss = { blockDialog = false }) {
                store.setBlocked(true, it)
                blockDialog = false
            }
        }

        if (confirmDelete) {
            AlertDialog(
                onDismissRequest = { confirmDelete = false },
                title = { Text("Delete ${type.label.lowercase()}?") },
                text = { Text("This can't be undone.") },
                confirmButton = { TextButton(onClick = { confirmDelete = false; store.delete() }) { Text("Delete", color = MaterialTheme.colorScheme.error) } },
                dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
            )
        }
    }
}

val ItemType.label get() = when (this) {
    ItemType.Epic -> "Epic"; ItemType.UserStory -> "User story"; ItemType.Task -> "Task"; ItemType.Issue -> "Issue"
}

/** Path segment of the Taiga web front-end for each type. */
val ItemType.webSegment get() = when (this) {
    ItemType.Epic -> "epic"; ItemType.UserStory -> "us"; ItemType.Task -> "task"; ItemType.Issue -> "issue"
}

@Composable
private fun PropertyRow(label: String, enabled: Boolean = false, onClick: (() -> Unit)? = null, value: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = enabled && onClick != null || (onClick != null && label == "User story")) { onClick?.invoke() }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.width(120.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Box(Modifier.weight(1f)) { value() }
    }
}

@Composable
private fun ChoiceProperty(
    label: String,
    choices: List<app.taigaclient.model.Choice>,
    selectedId: Long?,
    enabled: Boolean,
    open: (Pair<String, List<Choice>>) -> Unit,
) {
    val selected = choices.firstOrNull { it.id == selectedId }
    PropertyRow(label, enabled, onClick = { open(label to choices.sortedBy { it.order }.map { Choice(it.id, it.name, it.color) }) }) {
        if (selected != null) StatusPill(selected.name, selected.color) else Text("–")
    }
}

@Composable
private fun SectionTitle(title: String, action: (() -> Unit)? = null, actionIcon: androidx.compose.ui.graphics.vector.ImageVector = Icons.Filled.Edit) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 20.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        if (action != null) IconButton(onClick = action) { Icon(actionIcon, "Edit $title", Modifier.size(20.dp)) }
    }
}

/** Renders Taiga's server-side HTML (from Markdown) natively; raw text when no HTML is available. */
@Composable
fun RichText(html: String?, fallback: String) {
    val text = remember(html, fallback) {
        if (html.isNullOrBlank()) AnnotatedString(fallback)
        else AnnotatedString.fromHtml(html, linkStyles = TextLinkStyles())
    }
    SelectionContainer {
        Text(text, Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun CustomFieldRow(field: CustomField, canEdit: Boolean, onEdit: () -> Unit, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(enabled = canEdit) { if (field.isCheckbox) onToggle() else onEdit() }.padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(field.attribute.name, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (!field.isCheckbox) Text(field.value ?: "–", style = MaterialTheme.typography.bodyLarge)
        }
        if (field.isCheckbox) Checkbox(field.checked, { onToggle() }, enabled = canEdit)
    }
}

@Composable
private fun AttachmentRow(attachment: Attachment, canDelete: Boolean, onOpen: () -> Unit, onDelete: () -> Unit) {
    ListItem(
        leadingContent = { Icon(Icons.Filled.AttachFile, null) },
        headlineContent = { Text(attachment.name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = { Text("${humanSize(attachment.size)} · ${relativeTime(attachment.createdDate)}") },
        trailingContent = { if (canDelete) IconButton(onClick = onDelete) { Icon(Icons.Filled.Delete, "Delete attachment") } },
        modifier = Modifier.clickable(onClick = onOpen),
    )
}

private fun humanSize(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "%.1f MB".format(bytes / 1024.0 / 1024.0)
}

@Composable
private fun CommentRow(entry: HistoryEntry, canDelete: Boolean, onDelete: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        Avatar(entry.user.displayName, entry.user.photo, 32.dp)
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(entry.user.displayName, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f, fill = false))
                Text(
                    "  ${relativeTime(entry.createdAt)}${if (entry.editCommentDate != null) " · edited" else ""}",
                    style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (entry.isDeletedComment) {
                Text("Comment deleted", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                val text = remember(entry.commentHtml) {
                    if (entry.commentHtml.isNotBlank()) AnnotatedString.fromHtml(entry.commentHtml) else AnnotatedString(entry.comment)
                }
                SelectionContainer { Text(text, style = MaterialTheme.typography.bodyMedium) }
            }
        }
        if (canDelete && !entry.isDeletedComment) {
            IconButton(onClick = onDelete, Modifier.size(32.dp)) { Icon(Icons.Filled.Delete, "Delete comment", Modifier.size(18.dp)) }
        }
    }
}

@Composable
private fun ActivityRow(entry: HistoryEntry) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
        Text("${entry.user.displayName} · ${relativeTime(entry.createdAt)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        entry.changeSummaries().forEach { change ->
            val field = change.field.replace('_', ' ')
            Text(
                when {
                    change.from == null && change.to == null -> "Changed $field"
                    change.from.isNullOrBlank() -> "Set $field to ${change.to}"
                    change.to.isNullOrBlank() -> "Cleared $field (was ${change.from})"
                    else -> "Changed $field from ${change.from} to ${change.to}"
                },
                style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun CommentComposer(isSending: Boolean, onSend: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    Surface(tonalElevation = 3.dp) {
        Row(Modifier.fillMaxWidth().navigationBarsPadding().imePadding().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text, onValueChange = { text = it }, placeholder = { Text("Add a comment") },
                modifier = Modifier.weight(1f), maxLines = 5,
            )
            IconButton(onClick = { onSend(text); text = "" }, enabled = text.isNotBlank() && !isSending) {
                Icon(Icons.AutoMirrored.Filled.Send, "Send")
            }
        }
    }
}

@Composable
fun TextEditDialog(
    title: String,
    initial: String,
    multiline: Boolean,
    confirm: String = "Save",
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text, onValueChange = { text = it },
                singleLine = !multiline, minLines = if (multiline) 8 else 1,
                modifier = Modifier.fillMaxWidth(),
                supportingText = if (multiline) ({ Text("Markdown is supported") }) else null,
            )
        },
        confirmButton = { TextButton(onClick = { onSave(text) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
