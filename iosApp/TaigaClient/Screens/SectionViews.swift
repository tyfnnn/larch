import Shared
import SwiftUI

// MARK: - Epics

struct EpicsView: View {
    let taiga: TaigaApp
    let project: Project

    var body: some View {
        WithStore({ EpicsStore(api: taiga.api(), project: project) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: !state.epics.isEmpty, retry: store.refresh) {
                List {
                    Toggle("Open only", isOn: Binding(get: { state.hideClosed }, set: { store.setHideClosed(value: $0) }))
                    if state.visible.isEmpty {
                        ContentUnavailableView("No epics", systemImage: "square.stack.3d.up")
                    }
                    ForEach(state.visible, id: \.id) { epic in
                        NavigationLink(value: Route.item(project: project, type: .epic, id: epic.id)) {
                            HStack(spacing: 12) {
                                RoundedRectangle(cornerRadius: 2).fill(Color(taigaHex: epic.color) ?? .secondary).frame(width: 4)
                                VStack(alignment: .leading, spacing: 6) {
                                    HStack(alignment: .firstTextBaseline) {
                                        RefLabel(ref: epic.ref)
                                        Text(epic.subject).lineLimit(2)
                                    }
                                    if let counts = epic.userStoriesCounts, counts.total > 0 {
                                        ProgressView(value: counts.fraction)
                                        Text("\(counts.total) stories").font(.caption2).foregroundStyle(.secondary)
                                    }
                                }
                            }
                        }
                    }
                }
                .refreshable { store.refresh() }
            }
        }
    }
}

// MARK: - Wiki

struct WikiView: View {
    let taiga: TaigaApp
    let project: Project

    var body: some View {
        WithStore({ WikiStore(api: taiga.api(), project: project) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: !state.pages.isEmpty || !state.links.isEmpty, retry: store.refresh) {
                List {
                    if state.links.isEmpty && state.pages.isEmpty {
                        ContentUnavailableView {
                            Label("The wiki is empty", systemImage: "book")
                        } actions: {
                            if project.can(permission: "add_wiki_page") {
                                NavigationLink("Create home page", value: Route.wiki(project: project, slug: "home"))
                            }
                        }
                    }
                    if !state.links.isEmpty {
                        Section("Bookmarks") {
                            ForEach(state.links, id: \.id) { link in
                                NavigationLink(value: Route.wiki(project: project, slug: link.href)) {
                                    Label(link.title, systemImage: "doc.text")
                                }
                            }
                        }
                    }
                    if !state.unlinkedPages.isEmpty {
                        Section(state.links.isEmpty ? "Pages" : "Other pages") {
                            ForEach(state.unlinkedPages, id: \.id) { page in
                                NavigationLink(value: Route.wiki(project: project, slug: page.slug)) {
                                    Label(page.slug.replacingOccurrences(of: "-", with: " ").capitalized, systemImage: "doc.text")
                                }
                            }
                        }
                    }
                }
                .refreshable { store.refresh() }
            }
        }
    }
}
