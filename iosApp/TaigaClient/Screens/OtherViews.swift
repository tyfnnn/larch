import Shared
import SwiftUI

// MARK: - New item

struct NewItemView: View {
    let taiga: TaigaApp
    let project: Project
    let type: ItemType
    let milestoneId: Int64?
    let userStoryId: Int64?
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            WithStore({
                ItemEditorStore(
                    api: taiga.api(), project: project, type: type,
                    milestoneId: KotlinLong.from(milestoneId), userStoryId: KotlinLong.from(userStoryId), statusId: nil
                )
            }) { store, state in
                NewItemForm(project: project, type: type, store: store, state: state)
                    .onChange(of: state.createdId) { _, id in if id != nil { dismiss() } }
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                        ToolbarItem(placement: .confirmationAction) {
                            if state.isSaving { ProgressView() } else {
                                Button("Create", action: store.save).disabled(!state.canSave)
                            }
                        }
                    }
            }
            .navigationTitle("New \(type.label.lowercased())")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

private struct NewItemForm: View {
    let project: Project
    let type: ItemType
    let store: ItemEditorStore
    let state: ItemEditorState
    @FocusState private var subjectFocused: Bool

    var body: some View {
        let draft = state.draft
        Form {
            Section {
                TextField("Subject", text: Binding(get: { draft.subject }, set: { store.setSubject(value: $0) }), axis: .vertical)
                    .focused($subjectFocused)
                TextField("Description (Markdown)", text: Binding(get: { draft.description_ }, set: { store.setDescription(value: $0) }), axis: .vertical)
                    .lineLimit(4...12)
            }
            Section {
                picker("Status", store.statuses.map { ($0.id, $0.name) }, draft.statusId, allowNone: false) { store.setStatus(id: $0) }
                picker(
                    "Assigned to",
                    project.members.filter(\.isActive).sorted { $0.displayName.lowercased() < $1.displayName.lowercased() }.map { ($0.id, $0.displayName) },
                    draft.assigneeId, allowNone: true, noneLabel: "Unassigned"
                ) { store.setAssignee(id: $0) }
                if type == .issue {
                    picker("Type", store.issueTypes.map { ($0.id, $0.name) }, draft.typeId, allowNone: false) { store.setIssueType(id: $0) }
                    picker("Priority", store.priorities.map { ($0.id, $0.name) }, draft.priorityId, allowNone: false) { store.setPriority(id: $0) }
                    picker("Severity", store.severities.map { ($0.id, $0.name) }, draft.severityId, allowNone: false) { store.setSeverity(id: $0) }
                }
                if type == .userstory || type == .issue {
                    picker("Sprint", project.milestones.filter { !$0.closed }.map { ($0.id, $0.name) }, draft.milestoneId, allowNone: true, noneLabel: "None (backlog)") {
                        store.setMilestone(id: $0)
                    }
                }
            }
            if let error = state.error {
                Section { Label(error, systemImage: "exclamationmark.circle").foregroundStyle(.red) }
            }
        }
        .onAppear { subjectFocused = true }
    }

    private func picker(
        _ title: String,
        _ options: [(Int64, String)],
        _ selected: KotlinLong?,
        allowNone: Bool,
        noneLabel: String = "None",
        set: @escaping (KotlinLong?) -> Void
    ) -> some View {
        Picker(title, selection: Binding(get: { selected?.int64Value ?? -1 }, set: { set($0 == -1 ? nil : KotlinLong(value: $0)) })) {
            if allowNone || selected == nil { Text(noneLabel).tag(Int64(-1)) }
            ForEach(options, id: \.0) { id, name in Text(name).tag(id) }
        }
    }
}

// MARK: - Wiki page

struct WikiPageView: View {
    let taiga: TaigaApp
    let project: Project
    let slug: String

    var body: some View {
        WithStore({ WikiPageStore(api: taiga.api(), project: project, slug: slug) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: state.page != nil || state.isNew, retry: store.refresh) {
                if let draft = state.draft {
                    TextEditor(text: Binding(get: { draft }, set: { store.setDraft(text: $0) }))
                        .font(.body.monospaced())
                        .padding(.horizontal)
                } else if state.isNew {
                    ContentUnavailableView("This page doesn't exist yet", systemImage: "doc", description: Text(store.canEdit ? "Tap Edit to write it." : ""))
                } else if let page = state.page {
                    ScrollView {
                        VStack(alignment: .leading, spacing: 16) {
                            MarkdownText(markdown: page.content)
                            if let modified = page.modifiedDate {
                                Text("Last edited \(Format.relative(modified))").font(.caption).foregroundStyle(.secondary)
                            }
                        }
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding()
                    }
                }
            }
            .navigationTitle(slug.replacingOccurrences(of: "-", with: " ").capitalized)
            .navigationBarTitleDisplayMode(.inline)
            .navigationBarBackButtonHidden(state.isEditing)
            .toolbar {
                if state.isEditing {
                    ToolbarItem(placement: .cancellationAction) { Button("Cancel", action: store.cancelEditing) }
                    ToolbarItem(placement: .confirmationAction) {
                        if state.isSaving { ProgressView() } else { Button("Save", action: store.save) }
                    }
                } else if store.canEdit && state.load == .loaded {
                    ToolbarItem(placement: .topBarTrailing) { Button("Edit", action: store.startEditing) }
                }
            }
            .errorAlert(state.load == .failed ? nil : state.error, dismiss: store.dismissError)
        }
    }
}

// MARK: - Search

struct SearchView: View {
    let taiga: TaigaApp
    let project: Project

    var body: some View {
        WithStore({ SearchStore(api: taiga.api(), project: project) }) { store, state in
            List {
                if let results = state.results {
                    if results.count == 0 && !state.isSearching {
                        ContentUnavailableView.search(text: state.text)
                    }
                    group("Epics", results.epics, .epic)
                    group("User stories", results.userstories, .userstory)
                    group("Tasks", results.tasks, .task)
                    group("Issues", results.issues, .issue)
                    if !results.wikipages.isEmpty {
                        Section("Wiki") {
                            ForEach(results.wikipages, id: \.id) { hit in
                                NavigationLink(hit.slug, value: Route.wiki(project: project, slug: hit.slug))
                            }
                        }
                    }
                }
            }
            .overlay { if state.isSearching { ProgressView() } }
            .searchable(
                text: Binding(get: { state.text }, set: { store.setText(text: $0) }),
                placement: .navigationBarDrawer(displayMode: .always),
                prompt: "Search \(project.name)"
            )
            .navigationTitle("Search")
            .navigationBarTitleDisplayMode(.inline)
        }
    }

    @ViewBuilder
    private func group(_ title: String, _ hits: [SearchHit], _ type: ItemType) -> some View {
        if !hits.isEmpty {
            Section(title) {
                ForEach(hits, id: \.id) { hit in
                    NavigationLink(value: Route.item(project: project, type: type, id: hit.id)) {
                        HStack {
                            RefLabel(ref: hit.ref)
                            Text(hit.subject).lineLimit(2)
                            Spacer()
                            if let status = hit.statusExtraInfo { StatusPill(name: status.name, hex: status.color) }
                        }
                    }
                }
            }
        }
    }
}
