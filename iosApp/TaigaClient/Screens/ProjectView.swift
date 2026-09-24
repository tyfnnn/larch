import Shared
import SwiftUI

struct ProjectView: View {
    let taiga: TaigaApp
    let projectId: Int64

    var body: some View {
        WithStore({ ProjectStore(api: taiga.api(), projectId: projectId) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: state.project != nil, retry: store.refresh) {
                if let project = state.project {
                    ProjectTabs(taiga: taiga, project: project, sections: state.sections)
                }
            }
        }
    }
}

private struct ProjectTabs: View {
    let taiga: TaigaApp
    let project: Project
    let sections: [ProjectSection]
    @State private var selection: ProjectSection? = {
        #if DEBUG
        if let tab = DemoMode.tab { return ProjectSection.entries.first { $0.name.lowercased() == tab } }
        #endif
        return nil
    }()
    @State private var creating: ItemType?

    var body: some View {
        TabView(selection: Binding(get: { selection ?? sections.first }, set: { selection = $0 })) {
            ForEach(sections, id: \.self) { section in
                Tab(section.label, systemImage: section.icon, value: Optional(section)) {
                    sectionView(section)
                }
            }
        }
        .navigationTitle(project.name)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                NavigationLink(value: Route.search(project: project)) { Image(systemName: "magnifyingglass") }
                    .accessibilityLabel("Search")
            }
            if let type = creatableType {
                ToolbarItem(placement: .topBarTrailing) {
                    Button { creating = type } label: { Image(systemName: "plus") }
                        .accessibilityLabel("New \(type.label.lowercased())")
                }
            }
        }
        .sheet(item: Binding(get: { creating.map(IdentifiedType.init) }, set: { creating = $0?.type })) { wrapper in
            NewItemView(taiga: taiga, project: project, type: wrapper.type, milestoneId: nil, userStoryId: nil)
        }
    }

    private var current: ProjectSection? { selection ?? sections.first }

    private var creatableType: ItemType? {
        switch current {
        case .backlog?, .kanban?: project.can(permission: "add_us") ? .userstory : nil
        case .issues?: project.can(permission: "add_issue") ? .issue : nil
        case .epics?: project.can(permission: "add_epic") ? .epic : nil
        default: nil
        }
    }

    @ViewBuilder
    private func sectionView(_ section: ProjectSection) -> some View {
        switch section {
        case .backlog: BacklogView(taiga: taiga, project: project)
        case .kanban: KanbanView(taiga: taiga, project: project)
        case .issues: IssuesView(taiga: taiga, project: project)
        case .epics: EpicsView(taiga: taiga, project: project)
        default: WikiView(taiga: taiga, project: project)
        }
    }
}

struct IdentifiedType: Identifiable {
    let type: ItemType
    var id: String { type.name }
}

extension ProjectSection {
    var label: String {
        switch self {
        case .backlog: "Backlog"
        case .kanban: "Kanban"
        case .issues: "Issues"
        case .epics: "Epics"
        default: "Wiki"
        }
    }

    var icon: String {
        switch self {
        case .backlog: "list.bullet.rectangle"
        case .kanban: "rectangle.split.3x1"
        case .issues: "ladybug"
        case .epics: "square.stack.3d.up"
        default: "book"
        }
    }
}

/// One row for any work item, shaped like a GitHub Mobile list row: state icon, title, a meta line
/// ("#12 · In progress · 3 pts · 2/5 tasks"), labels, and assignees/comments on the right.
struct WorkItemRow: View {
    let item: WorkItem
    let project: Project

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            StateIcon(item: item, size: 17).padding(.top, 2)
            VStack(alignment: .leading, spacing: 4) {
                Text(item.subject)
                    .font(.body.weight(.medium))
                    .lineLimit(2)
                    .foregroundStyle(item.isClosed ? .secondary : .primary)
                HStack(spacing: 6) {
                    if item.isBlocked { Image(systemName: "nosign").font(.caption).foregroundStyle(.red).accessibilityLabel("Blocked") }
                    Text(meta).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                    if let due = item as? HasDueDate { DueBadge(item: due) }
                }
                let labels = itemLabels(item, project)
                if !labels.isEmpty {
                    FlowLayout(spacing: 4) {
                        ForEach(Array(labels.prefix(8).enumerated()), id: \.offset) { _, label in LabelChip(name: label.0, hex: label.1) }
                    }
                }
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 6) {
                AvatarStack(members: project.assignees(item: item), size: 24, max: 2)
                let comments = commentCount(item)
                if comments > 0 {
                    Label("\(comments)", systemImage: "bubble.left").font(.caption2).foregroundStyle(.secondary).labelStyle(.titleAndIcon)
                }
            }
        }
        .padding(.vertical, 2)
    }

    private var meta: String {
        var parts = ["#\(item.ref)"]
        if let status = item.statusExtraInfo?.name { parts.append(status) }
        if let story = item as? UserStory {
            if let points = story.totalPoints { parts.append("\(Format.points(points)) pts") }
            if !story.tasks.isEmpty { parts.append("\(story.closedTaskCount)/\(story.tasks.count) tasks") }
        }
        return parts.joined(separator: " · ")
    }
}

struct IssueChoices: View {
    let issue: Issue
    let project: Project

    var body: some View {
        let choices = [
            project.issueTypes.first { $0.id == issue.type?.int64Value },
            project.priorities.first { $0.id == issue.priority?.int64Value },
            project.severities.first { $0.id == issue.severity?.int64Value },
        ].compactMap { $0 }
        ForEach(choices, id: \.self) { choice in
            Text(choice.name).font(.caption).foregroundStyle(Color(taigaHex: choice.color) ?? .secondary).lineLimit(1)
        }
    }
}

struct DueBadge: View {
    let item: HasDueDate

    var body: some View {
        if let due = item.dueDate {
            let color: Color = switch item.dueState {
            case .pastdue: .red
            case .duesoon: .orange
            default: .secondary
            }
            Label(Format.shortDate(due), systemImage: "calendar").font(.caption).foregroundStyle(color)
        }
    }
}
