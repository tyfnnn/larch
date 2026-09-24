import Shared
import SwiftUI

struct ProjectsView: View {
    let taiga: TaigaApp
    let session: SessionStore
    let sessionState: SessionState
    @State private var addingAccount = false

    var body: some View {
        if let account = sessionState.active {
            WithStore({ ProjectsStore(api: taiga.api(), userId: account.userId) }) { store, state in
                LoadGate(load: state.load, error: state.error, hasContent: !state.projects.isEmpty, retry: store.refresh) {
                    List {
                        if state.visible.isEmpty && state.load == .loaded {
                            ContentUnavailableView(
                                state.query.isEmpty ? "No projects yet" : "No matching projects",
                                systemImage: "square.stack.3d.up.slash",
                                description: Text(state.query.isEmpty ? "Projects you're a member of on \(account.instance.displayHost) show up here." : "")
                            )
                        }
                        ForEach(state.visible, id: \.id) { project in
                            NavigationLink(value: Route.project(project.id)) {
                                ProjectRow(project: project)
                            }
                        }
                    }
                    .searchable(text: Binding(get: { state.query }, set: { store.setQuery(value: $0) }), prompt: "Filter projects")
                    .refreshable { store.refresh() }
                }
                .errorAlert(state.projects.isEmpty ? nil : state.error, dismiss: store.dismissError)
            }
            .navigationTitle("Projects")
            .toolbar {
                ToolbarItem(placement: .topBarTrailing) {
                    AccountMenu(session: session, sessionState: sessionState, account: account) { addingAccount = true }
                }
            }
            .sheet(isPresented: $addingAccount) {
                NavigationStack {
                    LoginView(taiga: taiga, isAddingAccount: true)
                        .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { addingAccount = false } } }
                }
            }
        }
    }
}

private struct AccountMenu: View {
    let session: SessionStore
    let sessionState: SessionState
    let account: Account
    let onAdd: () -> Void

    var body: some View {
        Menu {
            Section("\(account.username) · \(account.instance.displayHost)") {
                ForEach(sessionState.accounts, id: \.id) { other in
                    Button {
                        session.switchTo(accountId: other.id)
                    } label: {
                        if other.id == account.id {
                            Label("\(other.displayName) (\(other.instance.displayHost))", systemImage: "checkmark")
                        } else {
                            Text("\(other.displayName) (\(other.instance.displayHost))")
                        }
                    }
                }
            }
            Button("Add account", systemImage: "person.badge.plus", action: onAdd)
            Button("Sign out \(account.username)", systemImage: "rectangle.portrait.and.arrow.right", role: .destructive) {
                session.signOut(accountId: account.id)
            }
        } label: {
            AvatarView(name: account.displayName, photo: account.photo, size: 30)
        }
    }
}

private struct ProjectRow: View {
    let project: ProjectSummary

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            Group {
                if let logo = project.logoSmallUrl, let url = URL(string: logo) {
                    AsyncImage(url: url) { $0.resizable().scaledToFill() } placeholder: { Color.secondary.opacity(0.2) }
                        .clipShape(RoundedRectangle(cornerRadius: 8))
                } else {
                    AvatarView(name: project.name, photo: nil, size: 40)
                }
            }
            .frame(width: 40, height: 40)

            VStack(alignment: .leading, spacing: 3) {
                HStack(spacing: 4) {
                    Text(project.name).font(.headline).lineLimit(1)
                    if project.isPrivate { Image(systemName: "lock.fill").font(.caption2).foregroundStyle(.secondary) }
                }
                if !project.description_.isEmpty {
                    Text(project.description_).font(.subheadline).foregroundStyle(.secondary).lineLimit(2)
                }
                Text(modules).font(.caption2).foregroundStyle(.secondary)
                if project.blockedCode != nil {
                    Text("Blocked").font(.caption2).foregroundStyle(.red)
                }
            }
        }
        .padding(.vertical, 2)
    }

    private var modules: String {
        var list: [String] = []
        if project.isBacklogActivated { list.append("Scrum") }
        if project.isKanbanActivated { list.append("Kanban") }
        if project.isIssuesActivated { list.append("Issues") }
        if project.isEpicsActivated { list.append("Epics") }
        if project.isWikiActivated { list.append("Wiki") }
        list.append("\(project.members.count) members")
        return list.joined(separator: " · ")
    }
}
