import Shared
import SwiftUI

// GitHub Projects–inspired building blocks shared by the Kanban, Scrum and Issues screens.

/// A tag as a GitHub-style label: tinted pill with a coloured outline.
struct LabelChip: View {
    let name: String
    let hex: String?
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let color = Color(taigaHex: hex) ?? .secondary
        Text(name)
            .font(.caption2.weight(.medium))
            .lineLimit(1)
            .foregroundStyle(scheme == .dark ? color.mix(with: .white, by: 0.35) : color.mix(with: .black, by: 0.35))
            .padding(.horizontal, 7)
            .padding(.vertical, 2)
            .background(color.opacity(scheme == .dark ? 0.24 : 0.14), in: Capsule())
            .overlay(Capsule().strokeBorder(color.opacity(0.45), lineWidth: 1))
    }
}

/// Overlapping avatars, "+N" beyond `max`.
struct AvatarStack: View {
    let members: [ProjectMember]
    var size: CGFloat = 22
    var max = 3

    var body: some View {
        HStack(spacing: -6) {
            ForEach(members.prefix(max), id: \.id) { member in
                AvatarView(name: member.displayName, photo: member.photo, size: size)
                    .overlay(Circle().strokeBorder(Color(.systemBackground), lineWidth: 1.5))
            }
            if members.count > max {
                Text("+\(members.count - max)").font(.caption2).foregroundStyle(.secondary).padding(.leading, 8)
            }
        }
    }
}

/// Open/closed state in the item's status colour — GitHub's open circle / closed check.
struct StateIcon: View {
    let item: WorkItem
    var size: CGFloat = 16

    var body: some View {
        Image(systemName: item.isClosed ? "checkmark.circle" : "circle")
            .font(.system(size: size, weight: .semibold))
            .foregroundStyle(Color(taigaHex: item.statusExtraInfo?.color) ?? .accentColor)
            .accessibilityLabel(item.isClosed ? "Closed" : "Open")
    }
}

struct CountBadge: View {
    let text: String
    var highlight = false

    var body: some View {
        Text(text)
            .font(.caption.monospacedDigit())
            .foregroundStyle(highlight ? Color.red : .secondary)
            .padding(.horizontal, 8)
            .padding(.vertical, 2)
            .background(highlight ? Color.red.opacity(0.15) : Color(.tertiarySystemFill), in: Capsule())
    }
}

/// The labels shown for an item: issue type/priority/severity, then its tags.
func itemLabels(_ item: WorkItem, _ project: Project) -> [(String, String?)] {
    var labels: [(String, String?)] = []
    if let issue = item as? Issue {
        // GitHub's "priority: high" label convention keeps priority and severity apart.
        if let type = project.issueTypes.first(where: { $0.id == issue.type?.int64Value }) { labels.append((type.name, type.color)) }
        if let p = project.priorities.first(where: { $0.id == issue.priority?.int64Value }) { labels.append(("priority: \(p.name)", p.color)) }
        if let s = project.severities.first(where: { $0.id == issue.severity?.int64Value }) { labels.append(("severity: \(s.name)", s.color)) }
    }
    labels += item.tags.map { ($0.name, project.tagColor(tag: $0)) }
    return labels
}

func commentCount(_ item: WorkItem) -> Int32 {
    if let s = item as? UserStory { return s.totalComments }
    if let i = item as? Issue { return i.totalComments }
    if let t = item as? TaigaTask { return t.totalComments }
    return 0
}

/// A board card in the manner of GitHub Projects.
struct BoardCard: View {
    let item: WorkItem
    let project: Project
    var parentLabel: String? = nil

    var body: some View {
        let story = item as? UserStory
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 6) {
                StateIcon(item: item, size: 12)
                Text(verbatim: "#\(item.ref)").font(.caption).foregroundStyle(.secondary).monospacedDigit()
                if let parentLabel {
                    Text("· \(parentLabel)").font(.caption).foregroundStyle(.secondary).lineLimit(1)
                }
                Spacer(minLength: 0)
                if item.isBlocked { Image(systemName: "nosign").font(.caption).foregroundStyle(.red).accessibilityLabel("Blocked") }
            }
            Text(item.subject).font(.subheadline.weight(.medium)).lineLimit(3).multilineTextAlignment(.leading)
            let labels = itemLabels(item, project)
            if !labels.isEmpty {
                FlowLayout(spacing: 4) {
                    ForEach(Array(labels.prefix(6).enumerated()), id: \.offset) { _, label in LabelChip(name: label.0, hex: label.1) }
                }
            }
            HStack(spacing: 10) {
                if let story, !story.tasks.isEmpty {
                    HStack(spacing: 4) {
                        Image(systemName: "checklist").font(.caption2)
                        ProgressView(value: Double(story.closedTaskCount), total: Double(story.tasks.count)).frame(width: 28)
                        Text("\(story.closedTaskCount)/\(story.tasks.count)").font(.caption2).monospacedDigit()
                    }
                    .foregroundStyle(.secondary)
                }
                if let points = story?.totalPoints {
                    Text("\(Format.points(points)) pt").font(.caption2.weight(.semibold)).foregroundStyle(.secondary)
                        .padding(.horizontal, 5).padding(.vertical, 1)
                        .background(Color(.tertiarySystemFill), in: RoundedRectangle(cornerRadius: 4))
                }
                if let due = item as? HasDueDate { DueBadge(item: due) }
                let comments = commentCount(item)
                if comments > 0 { Label("\(comments)", systemImage: "bubble.left").font(.caption2).foregroundStyle(.secondary) }
                Spacer(minLength: 0)
                AvatarStack(members: project.assignees(item: item))
            }
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
        .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(Color(.separator).opacity(0.6)))
        .contentShape(RoundedRectangle(cornerRadius: 12))
    }
}

/// Wraps its children onto new lines (for label chips).
struct FlowLayout: Layout {
    var spacing: CGFloat = 4

    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let width = proposal.width ?? .infinity
        var x: CGFloat = 0, y: CGFloat = 0, rowHeight: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > 0 && x + size.width > width { x = 0; y += rowHeight + spacing; rowHeight = 0 }
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
        return CGSize(width: width == .infinity ? x : width, height: y + rowHeight)
    }

    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX, y = bounds.minY, rowHeight: CGFloat = 0
        for view in subviews {
            let size = view.sizeThatFits(.unspecified)
            if x > bounds.minX && x + size.width > bounds.maxX { x = bounds.minX; y += rowHeight + spacing; rowHeight = 0 }
            view.place(at: CGPoint(x: x, y: y), proposal: ProposedViewSize(size))
            x += size.width + spacing
            rowHeight = max(rowHeight, size.height)
        }
    }
}

/// GitHub Projects–style filter chips: assignee, labels and blocked, each a small menu.
/// Text search is attached separately with `.searchable`.
struct FilterChips: View {
    let filter: BoardFilter
    let options: FilterOptions
    let myUserId: Int64?
    let onChange: (BoardFilter) -> Void

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                if let me = myUserId, options.assignees.contains(where: { $0.id == me }) {
                    chip("Mine", selected: filter.assigneeIds.contains(KotlinLong(value: me))) {
                        onChange(filter.toggleAssignee(userId: me))
                    }
                }
                Menu {
                    if options.hasUnassigned {
                        Toggle("No assignee", isOn: Binding(get: { filter.unassigned }, set: { _ in onChange(filter.toggleUnassigned()) }))
                    }
                    ForEach(options.assignees, id: \.id) { member in
                        Toggle(member.displayName, isOn: Binding(
                            get: { filter.assigneeIds.contains(KotlinLong(value: member.id)) },
                            set: { _ in onChange(filter.toggleAssignee(userId: member.id)) }
                        ))
                    }
                } label: {
                    chipLabel(assigneeLabel, selected: !filter.assigneeIds.isEmpty || filter.unassigned, menu: true)
                }
                if !options.tags.isEmpty {
                    Menu {
                        ForEach(options.tags, id: \.name) { tag in
                            Toggle(tag.name, isOn: Binding(get: { filter.tags.contains(tag.name) }, set: { _ in onChange(filter.toggleTag(name: tag.name)) }))
                        }
                    } label: {
                        chipLabel(filter.tags.isEmpty ? "Labels" : filter.tags.count == 1 ? filter.tags.first! : "Labels (\(filter.tags.count))",
                                  selected: !filter.tags.isEmpty, menu: true)
                    }
                }
                if options.hasBlocked || filter.blockedOnly {
                    chip("Blocked", selected: filter.blockedOnly, icon: "nosign") { onChange(filter.toggleBlocked()) }
                }
                if filter.isActive {
                    Button("Clear") { onChange(filter.cleared()) }.font(.subheadline)
                }
            }
            .padding(.horizontal)
            .padding(.vertical, 6)
        }
    }

    private var assigneeLabel: String {
        let count = filter.assigneeIds.count + (filter.unassigned ? 1 : 0)
        if count == 0 { return "Assignee" }
        if count == 1, let id = filter.assigneeIds.first?.int64Value, let m = options.assignees.first(where: { $0.id == id }) { return m.displayName }
        return "Assignees (\(count))"
    }

    private func chip(_ title: String, selected: Bool, icon: String? = nil, action: @escaping () -> Void) -> some View {
        Button(action: action) { chipLabel(title, selected: selected, icon: icon) }.buttonStyle(.plain)
    }
}

/// The capsule used for every filter chip.
func chipLabel(_ title: String, selected: Bool, icon: String? = nil, menu: Bool = false) -> some View {
    HStack(spacing: 4) {
        if let icon { Image(systemName: icon) }
        Text(title).lineLimit(1)
        if menu { Image(systemName: "chevron.down").font(.caption2.weight(.semibold)) }
    }
    .font(.subheadline)
    .padding(.horizontal, 12)
    .padding(.vertical, 6)
    .foregroundStyle(selected ? Color.accentColor : .primary)
    .background(selected ? Color.accentColor.opacity(0.15) : Color(.secondarySystemFill), in: Capsule())
}

/// "+ Add item" that turns into an inline text field, like GitHub Projects.
struct QuickAddRow: View {
    let label: String
    let isAdding: Bool
    let onAdd: (String) -> Void
    @State private var editing = false
    @State private var text = ""
    @FocusState private var focused: Bool

    var body: some View {
        if editing {
            HStack {
                TextField("Title", text: $text)
                    .focused($focused)
                    .submitLabel(.done)
                    .onSubmit(submit)
                if isAdding {
                    ProgressView()
                } else {
                    Button(text.isEmpty ? "Cancel" : "Add", action: submit)
                }
            }
            .onAppear { focused = true }
        } else {
            Button {
                editing = true
            } label: {
                Label(label, systemImage: "plus").foregroundStyle(.secondary)
            }
        }
    }

    private func submit() {
        let trimmed = text.trimmingCharacters(in: .whitespaces)
        if trimmed.isEmpty { editing = false; return }
        onAdd(trimmed)
        text = ""
    }
}

/// Board or list presentation — GitHub Projects' views.
enum BoardViewMode: String, CaseIterable {
    case board, list

    var icon: String { self == .board ? "rectangle.split.3x1" : "list.bullet" }
}

/// A board of swipeable columns with a chip strip on top to jump between them.
struct ColumnBoard<Item: WorkItem, Card: View>: View {
    struct Column: Identifiable {
        let status: Shared.Status
        let items: [Item]
        let totalCount: Int
        let overLimit: Bool
        var id: Int64 { status.id }
    }

    let columns: [Column]
    let canAdd: Bool
    let isAdding: Bool
    let addLabel: String
    let onAdd: (String, Shared.Status) -> Void
    let onDrop: ((Int64, Shared.Status) -> Void)?
    @ViewBuilder let card: (Item) -> Card
    @State private var position: Int64?

    var body: some View {
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView(.horizontal, showsIndicators: false) {
                    HStack(spacing: 6) {
                        ForEach(columns) { column in
                            Button {
                                withAnimation { position = column.id }
                            } label: {
                                HStack(spacing: 5) {
                                    ColorDot(hex: column.status.color, size: 8)
                                    Text(column.status.name).lineLimit(1)
                                    Text("\(column.items.count)").foregroundStyle(.secondary).monospacedDigit()
                                }
                                .font(.subheadline)
                                .padding(.horizontal, 10).padding(.vertical, 5)
                                .background((position ?? columns.first?.id) == column.id ? Color.accentColor.opacity(0.15) : Color(.secondarySystemFill), in: Capsule())
                            }
                            .buttonStyle(.plain)
                            .id(column.id)
                        }
                    }
                    .padding(.horizontal)
                    .padding(.vertical, 6)
                }
                .onChange(of: position) { _, id in withAnimation { proxy.scrollTo(id, anchor: .center) } }
            }

            GeometryReader { geo in
                ScrollView(.horizontal, showsIndicators: false) {
                    LazyHStack(alignment: .top, spacing: 10) {
                        ForEach(columns) { column in
                            columnView(column).frame(width: geo.size.width - 52)
                        }
                    }
                    .scrollTargetLayout()
                    .padding(.horizontal, 16)
                }
                .scrollTargetBehavior(.viewAligned)
                .scrollPosition(id: $position, anchor: .leading)
            }
        }
    }

    private func columnView(_ column: Column) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                ColorDot(hex: column.status.color, size: 11)
                Text(column.status.name).font(.headline).lineLimit(1)
                Spacer()
                CountBadge(text: column.status.wipLimit.map { "\(column.totalCount) / \($0.intValue)" } ?? "\(column.items.count)", highlight: column.overLimit)
            }
            if column.overLimit {
                Text("Over the WIP limit").font(.caption2).foregroundStyle(.red)
            }
            ScrollView {
                LazyVStack(spacing: 8) {
                    ForEach(column.items, id: \.id) { item in card(item) }
                    if column.items.isEmpty {
                        Text(column.totalCount > 0 ? "No matching items" : "Nothing here yet")
                            .font(.caption).foregroundStyle(.secondary).padding(.vertical, 20)
                    }
                    if canAdd {
                        QuickAddRow(label: addLabel, isAdding: isAdding) { onAdd($0, column.status) }
                            .padding(.vertical, 6)
                            .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .padding(.bottom, 12)
            }
        }
        .padding(12)
        .frame(maxHeight: .infinity, alignment: .top)
        .background(Color(.systemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
        .overlay(RoundedRectangle(cornerRadius: 16).strokeBorder(Color(.separator).opacity(0.5)))
        .padding(.bottom, 8)
        .dropDestination(for: String.self) { ids, _ in
            guard let onDrop, let id = ids.first.flatMap(Int64.init) else { return false }
            onDrop(id, column.status)
            return true
        }
    }
}
