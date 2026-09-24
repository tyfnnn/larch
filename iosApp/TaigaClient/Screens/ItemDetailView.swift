import PhotosUI
import Shared
import SwiftUI
import UniformTypeIdentifiers

struct ItemDetailView: View {
    let taiga: TaigaApp
    let project: Project
    let type: ItemType
    let itemId: Int64

    var body: some View {
        WithStore({ ItemDetailStore(api: taiga.api(), project: project, type: type, itemId: itemId) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: state.item != nil, retry: store.refresh) {
                if let item = state.item {
                    ItemDetailContent(taiga: taiga, store: store, state: state, item: item)
                }
            }
            .navigationTitle(state.item.map { "\(type.label) #\($0.ref)" } ?? type.label)
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

private enum Editor: Identifiable {
    case subject(String), description(String), tags(String), blockNote, customText(CustomAttribute, String)
    var id: String {
        switch self {
        case .subject: "subject"
        case .description: "description"
        case .tags: "tags"
        case .blockNote: "block"
        case .customText(let attribute, _): "cf\(attribute.id)"
        }
    }
}

private struct ItemDetailContent: View {
    let taiga: TaigaApp
    let store: ItemDetailStore
    let state: ItemDetailState
    let item: WorkItem

    @Environment(\.dismiss) private var dismiss
    @Environment(\.openURL) private var openURL
    @State private var editor: Editor?
    @State private var comment = ""
    @State private var confirmDelete = false
    @State private var showActivity = false
    @State private var importingFile = false
    @State private var photoItem: PhotosPickerItem?
    @State private var creatingTask = false
    @FocusState private var commentFocused: Bool

    private var project: Project { store.project }
    private var canEdit: Bool { store.canEdit }

    var body: some View {
        List {
            header
            properties
            descriptionSection
            customFields
            children
            attachments
            comments
            activity
        }
        .listStyle(.insetGrouped)
        .refreshable { store.refresh() }
        .safeAreaInset(edge: .bottom) { if store.canComment { composer } }
        .toolbar { toolbar }
        .overlay(alignment: .top) { if state.isSaving { ProgressView().padding(6).background(.regularMaterial, in: Capsule()) } }
        .errorAlert(state.error, dismiss: store.dismissError)
        .onChange(of: state.deleted) { _, deleted in if deleted { dismiss() } }
        .sheet(item: $editor) { editor in editorSheet(editor) }
        .sheet(isPresented: $creatingTask) {
            NewItemView(taiga: taiga, project: project, type: .task, milestoneId: (item as? UserStory)?.milestone?.int64Value, userStoryId: item.id)
        }
        .fileImporter(isPresented: $importingFile, allowedContentTypes: [.item]) { result in
            guard case .success(let url) = result else { return }
            let scoped = url.startAccessingSecurityScopedResource()
            defer { if scoped { url.stopAccessingSecurityScopedResource() } }
            guard let data = try? Data(contentsOf: url) else { return }
            upload(name: url.lastPathComponent, data: data, mime: UTType(filenameExtension: url.pathExtension)?.preferredMIMEType)
        }
        .onChange(of: photoItem) { _, newItem in
            guard let newItem else { return }
            _Concurrency.Task {
                if let data = try? await newItem.loadTransferable(type: Data.self) {
                    let type = newItem.supportedContentTypes.first
                    upload(name: "photo.\(type?.preferredFilenameExtension ?? "jpg")", data: data, mime: type?.preferredMIMEType)
                }
                photoItem = nil
            }
        }
        .confirmationDialog("Delete this \(state.type.label.lowercased())?", isPresented: $confirmDelete, titleVisibility: .visible) {
            Button("Delete", role: .destructive) { store.delete() }
        } message: {
            Text("This can't be undone.")
        }
    }

    // MARK: Sections

    private var header: some View {
        Section {
            VStack(alignment: .leading, spacing: 10) {
                Text(item.subject)
                    .font(.title3.weight(.semibold))
                    .onTapGesture { if canEdit { editor = .subject(item.subject) } }
                if let epic = item as? Epic, let counts = epic.userStoriesCounts, counts.total > 0 {
                    ProgressView(value: counts.fraction)
                }
                if item.isBlocked {
                    Label(item.blockedNote.isEmpty ? "Blocked" : "Blocked: \(item.blockedNote)", systemImage: "nosign")
                        .font(.subheadline)
                        .foregroundStyle(.red)
                }
            }
            .padding(.vertical, 4)
        }
    }

    private var properties: some View {
        Section {
            menuRow("Status", options: store.statuses.map { ($0.id, $0.name, $0.color) }) { store.setStatus(statusId: $0) } label: {
                if let status = item.statusExtraInfo { StatusPill(name: status.name, hex: status.color) } else { Text("–") }
            }

            Menu {
                Button("Unassigned") { store.setAssignee(userId: nil) }
                ForEach(project.members.filter(\.isActive).sorted { $0.displayName.lowercased() < $1.displayName.lowercased() }, id: \.id) { member in
                    Button(member.displayName) { store.setAssignee(userId: KotlinLong(value: member.id)) }
                }
            } label: {
                row("Assigned to") {
                    if let assignee = item.assignedToExtraInfo {
                        HStack(spacing: 6) {
                            AvatarView(name: assignee.displayName, photo: assignee.photo, size: 22)
                            Text(assignee.displayName)
                        }
                    } else {
                        Text("Unassigned").foregroundStyle(.secondary)
                    }
                }
            }
            .disabled(!canEdit)

            if let issue = item as? Issue {
                choiceRow("Type", project.issueTypes, issue.type) { store.setIssueType(id: $0) }
                choiceRow("Priority", project.priorities, issue.priority) { store.setPriority(id: $0) }
                choiceRow("Severity", project.severities, issue.severity) { store.setSeverity(id: $0) }
            }

            if item is UserStory || item is Issue {
                let milestoneId = (item as? UserStory)?.milestone?.int64Value ?? (item as? Issue)?.milestone?.int64Value
                Menu {
                    Button("None (backlog)") { store.setMilestone(milestoneId: nil) }
                    ForEach(project.milestones.filter { !$0.closed }, id: \.id) { sprint in
                        Button(sprint.name) { store.setMilestone(milestoneId: KotlinLong(value: sprint.id)) }
                    }
                } label: {
                    row("Sprint") { Text(project.milestones.first { $0.id == milestoneId }?.name ?? (item as? UserStory)?.milestoneName ?? "None") }
                }
                .disabled(!canEdit)
            }

            if let story = item as? UserStory {
                ForEach(project.computableRoles, id: \.id) { role in
                    let current = story.pointsFor(roleId: role.id)
                    menuRow("\(role.name) points", options: project.points.map { ($0.id, $0.name, nil) }) { store.setPoints(roleId: role.id, pointsId: $0) } label: {
                        Text(project.points.first { $0.id == current?.int64Value }?.name ?? "?")
                    }
                }
                row("Total points") { Text(Format.points(story.totalPoints)) }
            }

            if let task = item as? TaigaTask, let story = task.userStoryExtraInfo, story.id != 0 {
                NavigationLink(value: Route.item(project: project, type: .userstory, id: story.id)) {
                    row("User story") { Text(verbatim: "#\(story.ref) \(story.subject)").lineLimit(1) }
                }
            }

            if let dated = item as? HasDueDate {
                DueDateRow(dueDate: dated.dueDate, enabled: canEdit) { store.setDueDate(isoDate: $0) }
            }

            Toggle("Blocked", isOn: Binding(get: { item.isBlocked }, set: { blocked in
                if blocked { editor = .blockNote } else { store.setBlocked(blocked: false, note: "") }
            }))
            .disabled(!canEdit)

            Button { if canEdit { editor = .tags(item.tags.map(\.name).joined(separator: ", ")) } } label: {
                row("Tags") {
                    if item.tags.isEmpty { Text("None").foregroundStyle(.secondary) } else {
                        Text(item.tags.map(\.name).joined(separator: ", ")).lineLimit(2)
                    }
                }
            }
            .buttonStyle(.plain)

            if let owner = item.ownerExtraInfo {
                row("Created") { Text("\(owner.displayName) · \(Format.relative(item.createdDate))").font(.subheadline) }
            }
        }
    }

    private var descriptionSection: some View {
        Section {
            if let text = item.description_, !text.isEmpty {
                MarkdownText(markdown: text)
            } else {
                Text("No description").foregroundStyle(.secondary)
            }
        } header: {
            HStack {
                Text("Description")
                Spacer()
                if canEdit {
                    Button("Edit") { editor = .description(item.description_ ?? "") }.textCase(nil)
                }
            }
        }
    }

    @ViewBuilder
    private var customFields: some View {
        if !state.customFields.isEmpty {
            Section("Custom fields") {
                ForEach(state.customFields, id: \.attribute.id) { field in
                    if field.isCheckbox {
                        Toggle(field.attribute.name, isOn: Binding(get: { field.checked }, set: { store.setCustomField(attributeId: field.attribute.id, value: String($0)) }))
                            .disabled(!canEdit)
                    } else if !field.attribute.options.isEmpty {
                        Menu {
                            Button("None") { store.setCustomField(attributeId: field.attribute.id, value: nil) }
                            ForEach(field.attribute.options, id: \.self) { option in
                                Button(option) { store.setCustomField(attributeId: field.attribute.id, value: option) }
                            }
                        } label: { row(field.attribute.name) { Text(field.value ?? "–") } }
                        .disabled(!canEdit)
                    } else {
                        Button { if canEdit { editor = .customText(field.attribute, field.value ?? "") } } label: {
                            row(field.attribute.name) { Text(field.value ?? "–").lineLimit(3) }
                        }
                        .buttonStyle(.plain)
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var children: some View {
        if state.type == .userstory || state.type == .epic {
            Section {
                if state.children.isEmpty { Text("None yet").foregroundStyle(.secondary) }
                ForEach(state.children, id: \.id) { child in
                    NavigationLink(value: Route.item(project: project, type: child.itemType, id: child.id)) {
                        WorkItemRow(item: child, project: project)
                    }
                }
            } header: {
                HStack {
                    Text(state.type == .userstory ? "Tasks" : "User stories")
                    Spacer()
                    if state.type == .userstory && project.can(permission: "add_task") {
                        Button { creatingTask = true } label: { Image(systemName: "plus") }.accessibilityLabel("New task")
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var attachments: some View {
        if !state.attachments.isEmpty || canEdit {
            Section {
                ForEach(state.attachments, id: \.id) { attachment in
                    Button {
                        if let url = attachment.url.flatMap(URL.init(string:)) { openURL(url) }
                    } label: {
                        Label {
                            VStack(alignment: .leading) {
                                Text(attachment.name).lineLimit(1)
                                Text("\(ByteCountFormatter.string(fromByteCount: attachment.size, countStyle: .file)) · \(Format.relative(attachment.createdDate))")
                                    .font(.caption).foregroundStyle(.secondary)
                            }
                        } icon: { Image(systemName: "paperclip") }
                    }
                    .swipeActions {
                        if canEdit { Button("Delete", role: .destructive) { store.deleteAttachment(attachment: attachment) } }
                    }
                }
            } header: {
                HStack {
                    Text("Attachments")
                    Spacer()
                    if canEdit {
                        Menu {
                            Button("Choose file", systemImage: "doc") { importingFile = true }
                            PhotosPicker(selection: $photoItem, matching: .images) { Label("Choose photo", systemImage: "photo") }
                        } label: { Image(systemName: "plus") }
                        .accessibilityLabel("Attach")
                    }
                }
            }
        }
    }

    private var comments: some View {
        Section("Comments (\(state.comments.filter { !$0.isDeletedComment }.count))") {
            if state.comments.isEmpty { Text("No comments yet").foregroundStyle(.secondary) }
            ForEach(state.comments, id: \.id) { entry in
                HStack(alignment: .top, spacing: 10) {
                    AvatarView(name: entry.user.displayName, photo: entry.user.photo, size: 30)
                    VStack(alignment: .leading, spacing: 3) {
                        HStack {
                            Text(entry.user.displayName).font(.subheadline.weight(.semibold))
                            Text(Format.relative(entry.createdAt) + (entry.editCommentDate != nil ? " · edited" : ""))
                                .font(.caption).foregroundStyle(.secondary)
                        }
                        if entry.isDeletedComment {
                            Text("Comment deleted").foregroundStyle(.secondary).italic()
                        } else {
                            MarkdownText(markdown: entry.comment)
                        }
                    }
                }
                .swipeActions {
                    let mine = entry.user.pk?.int64Value == taiga.accounts.active?.userId
                    if (mine || project.iAmAdmin) && !entry.isDeletedComment {
                        Button("Delete", role: .destructive) { store.deleteComment(entry: entry) }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private var activity: some View {
        if !state.activity.isEmpty {
            Section {
                DisclosureGroup("Activity (\(state.activity.count))", isExpanded: $showActivity) {
                    ForEach(state.activity.prefix(30), id: \.id) { entry in
                        VStack(alignment: .leading, spacing: 2) {
                            Text("\(entry.user.displayName) · \(Format.relative(entry.createdAt))").font(.caption).foregroundStyle(.secondary)
                            ForEach(entry.changeSummaries(), id: \.field) { change in
                                Text(describe(change)).font(.footnote).lineLimit(3)
                            }
                        }
                    }
                }
            }
        }
    }

    private var composer: some View {
        HStack(alignment: .bottom, spacing: 8) {
            TextField("Add a comment", text: $comment, axis: .vertical)
                .lineLimit(1...5)
                .focused($commentFocused)
                .padding(.horizontal, 12)
                .padding(.vertical, 8)
                .background(Color(.secondarySystemBackground), in: RoundedRectangle(cornerRadius: 18))
            Button {
                store.addComment(text: comment)
                comment = ""
                commentFocused = false
            } label: {
                Image(systemName: "arrow.up.circle.fill").font(.title)
            }
            .disabled(comment.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty || state.isSaving)
            .accessibilityLabel("Send comment")
        }
        .padding(.horizontal)
        .padding(.vertical, 8)
        .background(.bar)
    }

    @ToolbarContentBuilder
    private var toolbar: some ToolbarContent {
        ToolbarItemGroup(placement: .topBarTrailing) {
            Button {
                store.toggleWatch()
            } label: {
                Image(systemName: item.isWatcher ? "eye.fill" : "eye")
            }
            .accessibilityLabel(item.isWatcher ? "Stop watching" : "Watch")

            Menu {
                Button {
                    store.toggleVote()
                } label: {
                    Label(item.isVoter ? "Remove vote (\(item.totalVoters))" : "Vote (\(item.totalVoters))", systemImage: item.isVoter ? "hand.thumbsup.fill" : "hand.thumbsup")
                }
                if let url = webURL {
                    Link(destination: url) { Label("Open in browser", systemImage: "safari") }
                    ShareLink(item: url) { Label("Share link", systemImage: "square.and.arrow.up") }
                }
                if store.canDelete {
                    Button("Delete", systemImage: "trash", role: .destructive) { confirmDelete = true }
                }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
        }
    }

    // MARK: Helpers

    private var webURL: URL? {
        taiga.accounts.active.flatMap { URL(string: $0.instance.itemWebUrl(projectSlug: project.slug, kind: state.type.webSegment, ref: item.ref)) }
    }

    private func upload(name: String, data: Data, mime: String?) {
        store.uploadAttachment(fileName: name, data: data, mimeType: mime ?? "application/octet-stream")
    }

    private func describe(_ change: FieldChange) -> String {
        let field = change.field.replacingOccurrences(of: "_", with: " ")
        switch (change.from, change.to) {
        case (nil, nil): return "Changed \(field)"
        case (let from?, let to?) where !from.isEmpty && !to.isEmpty: return "Changed \(field) from \(from) to \(to)"
        case (_, let to?) where !to.isEmpty: return "Set \(field) to \(to)"
        case (let from?, _): return "Cleared \(field) (was \(from))"
        default: return "Changed \(field)"
        }
    }

    private func row<V: View>(_ label: String, @ViewBuilder value: () -> V) -> some View {
        HStack {
            Text(label).foregroundStyle(.secondary)
            Spacer(minLength: 16)
            value()
        }
        .contentShape(Rectangle())
    }

    private func menuRow<V: View>(_ label: String, options: [(Int64, String, String?)], select: @escaping (Int64) -> Void, @ViewBuilder label value: () -> V) -> some View {
        Menu {
            ForEach(options, id: \.0) { id, name, _ in Button(name) { select(id) } }
        } label: {
            row(label, value: value)
        }
        .disabled(!canEdit)
    }

    private func choiceRow(_ label: String, _ choices: [Shared.Choice], _ selected: KotlinLong?, select: @escaping (Int64) -> Void) -> some View {
        menuRow(label, options: choices.map { ($0.id, $0.name, $0.color) }, select: select) {
            if let choice = choices.first(where: { $0.id == selected?.int64Value }) {
                StatusPill(name: choice.name, hex: choice.color)
            } else {
                Text("–")
            }
        }
    }

    @ViewBuilder
    private func editorSheet(_ editor: Editor) -> some View {
        switch editor {
        case .subject(let text):
            TextEditorSheet(title: "Subject", initial: text, multiline: false) { store.setSubject(subject: $0) }
        case .description(let text):
            TextEditorSheet(title: "Description", initial: text, multiline: true) { store.setDescription(description: $0) }
        case .tags(let text):
            TextEditorSheet(title: "Tags", initial: text, multiline: false, footer: "Separate tags with commas.") { value in
                let existing = Dictionary(item.tags.map { ($0.name, $0) }, uniquingKeysWith: { a, _ in a })
                var seen = Set<String>()
                let names = value.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty && seen.insert($0).inserted }
                store.setTags(tags: names.map { existing[$0] ?? Tag(name: $0, color: nil) })
            }
        case .blockNote:
            TextEditorSheet(title: "Why is it blocked?", initial: "", multiline: false, confirm: "Block") { store.setBlocked(blocked: true, note: $0) }
        case .customText(let attribute, let text):
            TextEditorSheet(title: attribute.name, initial: text, multiline: attribute.type == "multiline" || attribute.type == "richtext") {
                store.setCustomField(attributeId: attribute.id, value: $0.isEmpty ? nil : $0)
            }
        }
    }
}

private struct DueDateRow: View {
    let dueDate: String?
    let enabled: Bool
    let onChange: (String?) -> Void
    @State private var picking = false
    @State private var date = Date()

    var body: some View {
        Button {
            date = Format.date(dueDate) ?? Date()
            picking = true
        } label: {
            HStack {
                Text("Due date").foregroundStyle(.secondary)
                Spacer()
                Text(dueDate.map(Format.shortDate) ?? "None").foregroundStyle(dueDate == nil ? .secondary : .primary)
            }
        }
        .buttonStyle(.plain)
        .disabled(!enabled)
        .sheet(isPresented: $picking) {
            NavigationStack {
                DatePicker("Due date", selection: $date, displayedComponents: .date)
                    .datePickerStyle(.graphical)
                    .padding()
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("Clear", role: .destructive) { onChange(nil); picking = false }
                        }
                        ToolbarItem(placement: .confirmationAction) {
                            Button("Set") { onChange(Format.dayString(date)); picking = false }
                        }
                    }
            }
            .presentationDetents([.medium, .large])
        }
    }
}

struct TextEditorSheet: View {
    let title: String
    let initial: String
    let multiline: Bool
    var footer: String? = nil
    var confirm = "Save"
    let onSave: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        NavigationStack {
            Form {
                Section {
                    if multiline {
                        TextEditor(text: $text).frame(minHeight: 240).focused($focused)
                    } else {
                        TextField(title, text: $text).focused($focused)
                    }
                } footer: {
                    if let footer { Text(footer) } else if multiline { Text("Markdown is supported.") }
                }
            }
            .navigationTitle(title)
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button(confirm) { onSave(text); dismiss() }
                }
            }
            .onAppear {
                text = initial
                focused = true
            }
        }
        .presentationDetents(multiline ? [.large] : [.medium])
    }
}
