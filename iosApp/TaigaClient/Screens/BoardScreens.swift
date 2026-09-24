import Charts
import Shared
import SwiftUI

// MARK: - Kanban

struct KanbanView: View {
    let taiga: TaigaApp
    let project: Project
    @State private var mode: BoardViewMode = .board

    var body: some View {
        WithStore({ KanbanStore(api: taiga.api(), project: project) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: !state.columns.isEmpty, retry: store.refresh) {
                VStack(spacing: 0) {
                    HStack(spacing: 0) {
                        FilterChips(filter: state.filter, options: state.filterOptions, myUserId: taiga.accounts.active?.userId) { store.setFilter(filter: $0) }
                        viewToggle
                    }
                    if !project.swimlanes.isEmpty { swimlanePicker(store: store, state: state) }
                    switch mode {
                    case .board: board(store: store, state: state)
                    case .list: list(store: store, state: state)
                    }
                }
                .searchable(text: Binding(get: { state.filter.text }, set: { store.setFilter(filter: state.filter.withText(value: $0)) }),
                            prompt: "Filter by title, #ref or label")
            }
            .errorAlert(state.load == .failed ? nil : state.error, dismiss: store.dismissError)
        }
    }

    private var viewToggle: some View {
        let next: BoardViewMode = mode == .board ? .list : .board
        return Button { withAnimation { mode = next } } label: { Image(systemName: next.icon) }
            .accessibilityLabel("Show as \(next.rawValue)")
            .padding(.trailing)
    }

    private func swimlanePicker(store: KanbanStore, state: KanbanState) -> some View {
        Picker("Swimlane", selection: Binding(get: { state.swimlaneId?.int64Value ?? -1 }, set: { store.selectSwimlane(id: $0 == -1 ? nil : KotlinLong(value: $0)) })) {
            Text("All swimlanes").tag(Int64(-1))
            ForEach(project.swimlanes, id: \.id) { lane in Text(lane.name).tag(lane.id) }
        }
        .pickerStyle(.menu)
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(.horizontal)
    }

    private func board(store: KanbanStore, state: KanbanState) -> some View {
        ColumnBoard(
            columns: state.columns.map { .init(status: $0.status, items: $0.stories, totalCount: Int($0.totalCount), overLimit: $0.isOverWipLimit) },
            canAdd: project.can(permission: "add_us"),
            isAdding: state.isAdding,
            addLabel: "Add story",
            onAdd: { store.quickAdd(subject: $0, statusId: $1.id) },
            onDrop: { id, status in
                if let story = state.columns.flatMap(\.stories).first(where: { $0.id == id }) { store.move(story: story, toStatusId: status.id) }
            }
        ) { story in
            NavigationLink(value: Route.item(project: project, type: .userstory, id: story.id)) {
                BoardCard(item: story, project: project)
            }
            .buttonStyle(.plain)
            .draggable(String(story.id))
            .contextMenu { moveMenu(story: story, current: story.status_?.int64Value, statuses: state.columns.map(\.status), store: store) }
        }
        .background(Color(.systemBackground))
        .refreshable { store.refresh() }
    }

    private func list(store: KanbanStore, state: KanbanState) -> some View {
        List {
            ForEach(state.columns, id: \.status.id) { column in
                CollapsibleSection(title: column.status.name, color: column.status.color, count: "\(column.stories.count)") {
                    ForEach(column.stories, id: \.id) { story in
                        NavigationLink(value: Route.item(project: project, type: .userstory, id: story.id)) {
                            WorkItemRow(item: story, project: project)
                        }
                        .contextMenu { moveMenu(story: story, current: story.status_?.int64Value, statuses: state.columns.map(\.status), store: store) }
                    }
                }
            }
        }
        .listStyle(.plain)
        .refreshable { store.refresh() }
    }

    @ViewBuilder
    private func moveMenu(story: UserStory, current: Int64?, statuses: [Shared.Status], store: KanbanStore) -> some View {
        if project.can(permission: "modify_us") {
            Section("Move to") {
                ForEach(statuses.filter { $0.id != current }, id: \.id) { status in
                    Button(status.name) { store.move(story: story, toStatusId: status.id) }
                }
            }
        }
    }
}

/// A list section whose header collapses it — GitHub Projects' "group by".
struct CollapsibleSection<Content: View>: View {
    let title: String
    var color: String? = nil
    let count: String
    var subtitle: String? = nil
    var initiallyExpanded = true
    @ViewBuilder let content: () -> Content
    @State private var expanded: Bool?

    var body: some View {
        Section(isExpanded: Binding(get: { expanded ?? initiallyExpanded }, set: { expanded = $0 })) {
            content()
        } header: {
            HStack(spacing: 8) {
                if let color { ColorDot(hex: color) }
                VStack(alignment: .leading, spacing: 1) {
                    Text(title).font(.headline).foregroundStyle(.primary).textCase(nil).lineLimit(1)
                    if let subtitle { Text(subtitle).font(.caption).foregroundStyle(.secondary).textCase(nil).lineLimit(1) }
                }
                Spacer()
                CountBadge(text: count)
            }
        }
    }
}

// MARK: - Backlog (Scrum)

/// The Scrum overview, shaped like GitHub Projects' iterations: the current sprint as a hero card,
/// sprints as collapsible groups, the backlog. Swipe a backlog story to plan it into the current
/// sprint; swipe a sprint story to send it back.
struct BacklogView: View {
    let taiga: TaigaApp
    let project: Project
    @State private var creatingSprint = false

    var body: some View {
        WithStore({ BacklogStore(api: taiga.api(), project: project) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: !state.backlog.isEmpty || !state.sprints.isEmpty, retry: store.refresh) {
                BacklogList(project: project, store: store, state: state, myUserId: taiga.accounts.active?.userId) { creatingSprint = true }
            }
            .errorAlert(state.load == .failed ? nil : state.error, dismiss: store.dismissError)
            .sheet(isPresented: $creatingSprint) {
                NewSprintSheet(number: (project.totalMilestones.map { Int($0.intValue) } ?? state.sprints.count) + 1) { name, start, end in
                    store.createSprint(name: name, start: start, finish: end)
                }
            }
        }
    }
}

private struct BacklogList: View {
    let project: Project
    let store: BacklogStore
    let state: BacklogState
    let myUserId: Int64?
    let onNewSprint: () -> Void

    var body: some View {
        List {
            Section {
                FilterChips(filter: state.filter, options: state.filterOptions, myUserId: myUserId) { store.setFilter(filter: $0) }
                    .listRowInsets(EdgeInsets())
                    .listRowBackground(Color.clear)
                if let current = state.currentSprint {
                    NavigationLink(value: Route.sprint(project: project, milestoneId: current.milestone.id)) {
                        CurrentSprintCard(sprint: current)
                    }
                } else {
                    VStack(alignment: .leading, spacing: 6) {
                        Text("No sprint running").font(.headline)
                        Text("Plan one to start moving stories out of the backlog.").font(.subheadline).foregroundStyle(.secondary)
                        if project.can(permission: "add_milestone") { Button("New sprint", action: onNewSprint).buttonStyle(.borderedProminent) }
                    }
                }
            }

            ForEach(state.sprints, id: \.milestone.id) { sprint in
                sprintSection(sprint, isCurrent: sprint.milestone.id == state.currentSprint?.milestone.id)
            }

            CollapsibleSection(
                title: "Backlog",
                count: "\(state.backlogTotal.map { Int($0.intValue) } ?? state.backlog.count)",
                subtitle: "\(Format.points(state.backlogPoints)) pts estimated"
            ) {
                if project.can(permission: "add_us") {
                    QuickAddRow(label: "Add story to backlog", isAdding: state.isAdding) { store.quickAdd(subject: $0, milestoneId: nil) }
                }
                if state.backlog.isEmpty {
                    Text(state.filter.isActive ? "No matching stories" : "The backlog is empty").foregroundStyle(.secondary)
                }
                ForEach(state.backlog, id: \.id) { story in
                    storyRow(story)
                        .swipeActions(edge: .leading) {
                            if project.can(permission: "modify_us"), let current = state.currentSprint {
                                Button { store.moveToCurrentSprint(story: story) } label: {
                                    Label(current.milestone.name, systemImage: "flag")
                                }
                                .tint(.accentColor)
                            }
                        }
                        .onAppear { if story.id == state.backlog.last?.id { store.loadMore() } }
                }
                if state.loadingMore { ProgressView().frame(maxWidth: .infinity) }
            }

            if project.can(permission: "add_milestone") && state.currentSprint != nil {
                Section { Button("New sprint", systemImage: "plus", action: onNewSprint) }
            }
        }
        .listStyle(.insetGrouped)
        .searchable(text: Binding(get: { state.filter.text }, set: { store.setFilter(filter: state.filter.withText(value: $0)) }), prompt: "Filter stories")
        .refreshable { store.refresh() }
    }

    private func sprintSection(_ sprint: SprintSummary, isCurrent: Bool) -> some View {
        CollapsibleSection(
            title: sprint.milestone.name + (isCurrent ? (sprint.isCurrent ? " · Current" : sprint.isOverdue ? " · Overdue" : " · Next") : ""),
            count: "\(sprint.stories.count)",
            subtitle: "\(Format.shortDate(sprint.milestone.estimatedStart)) – \(Format.shortDate(sprint.milestone.estimatedFinish)) · \(sprint.timing) · \(Format.points(sprint.points)) pts",
            initiallyExpanded: false
        ) {
            NavigationLink(value: Route.sprint(project: project, milestoneId: sprint.milestone.id)) {
                Label("Open sprint board", systemImage: "rectangle.split.3x1")
            }
            if project.can(permission: "add_us") {
                QuickAddRow(label: "Add story to sprint", isAdding: state.isAdding) { store.quickAdd(subject: $0, milestoneId: KotlinLong(value: sprint.milestone.id)) }
            }
            ForEach(sprint.stories, id: \.id) { story in
                storyRow(story)
                    .swipeActions(edge: .trailing) {
                        if project.can(permission: "modify_us") {
                            Button { store.moveToSprint(story: story, milestoneId: nil) } label: {
                                Label("Backlog", systemImage: "arrow.uturn.backward")
                            }
                            .tint(.orange)
                        }
                    }
            }
        }
    }

    private func storyRow(_ story: UserStory) -> some View {
        NavigationLink(value: Route.item(project: project, type: .userstory, id: story.id)) {
            WorkItemRow(item: story, project: project)
        }
        .contextMenu {
            if project.can(permission: "modify_us") {
                Section("Plan into") {
                    ForEach(state.sprints, id: \.milestone.id) { sprint in
                        Button(sprint.milestone.name) { store.moveToSprint(story: story, milestoneId: KotlinLong(value: sprint.milestone.id)) }
                    }
                    if story.milestone != nil {
                        Button("Backlog") { store.moveToSprint(story: story, milestoneId: nil) }
                    }
                }
            }
        }
    }
}

/// The current iteration at a glance: name, time left, progress.
private struct CurrentSprintCard: View {
    let sprint: SprintSummary

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text(sprint.isCurrent ? "CURRENT SPRINT" : sprint.isOverdue ? "OVERDUE SPRINT" : "NEXT SPRINT")
                    .font(.caption2.weight(.bold))
                    .foregroundStyle(sprint.isOverdue ? Color.red : Color.accentColor)
                Spacer()
                Label(sprint.timing, systemImage: "timer").font(.caption).foregroundStyle(.secondary)
            }
            Text(sprint.milestone.name).font(.title3.weight(.semibold))
            Text("\(Format.shortDate(sprint.milestone.estimatedStart)) – \(Format.shortDate(sprint.milestone.estimatedFinish))")
                .font(.caption).foregroundStyle(.secondary)
            ProgressView(value: sprint.progress).tint(sprint.isOverdue ? .red : .accentColor)
            HStack(spacing: 24) {
                stat("\(Int(sprint.progress * 100))%", sprint.points > 0 ? "of points" : "of stories")
                stat("\(Format.points(sprint.closedPoints))/\(Format.points(sprint.points))", "points")
                stat("\(sprint.closedStoryCount)/\(sprint.storyCount)", "stories")
            }
        }
        .padding(.vertical, 6)
    }

    private func stat(_ value: String, _ label: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(value).font(.headline).monospacedDigit()
            Text(label).font(.caption2).foregroundStyle(.secondary)
        }
    }
}

private struct NewSprintSheet: View {
    let number: Int
    let onCreate: (String, String, String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @State private var start = Date()
    @State private var end = Calendar.current.date(byAdding: .day, value: 13, to: Date())!

    var body: some View {
        NavigationStack {
            Form {
                TextField("Name", text: $name)
                DatePicker("Start", selection: $start, displayedComponents: .date)
                DatePicker("End", selection: $end, in: start..., displayedComponents: .date)
                Picker("Length", selection: Binding(get: { weeks }, set: { end = Calendar.current.date(byAdding: .day, value: $0 * 7 - 1, to: start)! })) {
                    ForEach(1...4, id: \.self) { Text("\($0) week\($0 == 1 ? "" : "s")").tag($0) }
                    Text("Custom").tag(0)
                }
                .pickerStyle(.menu)
            }
            .navigationTitle("New sprint")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Create") {
                        onCreate(name, Format.dayString(start), Format.dayString(end))
                        dismiss()
                    }
                    .disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            }
            .onAppear { if name.isEmpty { name = "Sprint \(number)" } }
        }
        .presentationDetents([.medium])
    }

    private var weeks: Int {
        let days = (Calendar.current.dateComponents([.day], from: start, to: end).day ?? 0) + 1
        return days % 7 == 0 && (1...4).contains(days / 7) ? days / 7 : 0
    }
}

// MARK: - Sprint (taskboard + insights)

/// A sprint in three views, like a GitHub Project: a board of task columns, the stories with their
/// task progress, and insights with the burndown.
struct SprintView: View {
    enum Tab: String, CaseIterable { case board = "Board", stories = "Stories", insights = "Insights" }

    let taiga: TaigaApp
    let project: Project
    let milestoneId: Int64
    @State private var tab: Tab = {
        #if DEBUG
        if let t = DemoMode.tab, let match = Tab.allCases.first(where: { $0.rawValue.lowercased() == t }) { return match }
        #endif
        return .board
    }()
    @State private var creatingTask = false

    var body: some View {
        WithStore({ TaskboardStore(api: taiga.api(), project: project, milestoneId: milestoneId) }) { store, state in
            LoadGate(load: state.load, error: state.error, hasContent: state.milestone != nil, retry: store.refresh) {
                VStack(spacing: 0) {
                    Picker("View", selection: $tab) {
                        ForEach(Tab.allCases, id: \.self) { Text($0.rawValue).tag($0) }
                    }
                    .pickerStyle(.segmented)
                    .padding(.horizontal)
                    .padding(.top, 4)
                    if tab != .insights {
                        FilterChips(filter: state.filter, options: state.filterOptions, myUserId: taiga.accounts.active?.userId) { store.setFilter(filter: $0) }
                    }
                    switch tab {
                    case .board: taskBoard(store: store, state: state)
                    case .stories: storiesList(store: store, state: state)
                    case .insights: SprintInsights(summary: state.summary, stats: state.stats)
                    }
                }
            }
            .navigationTitle(state.milestone?.name ?? "Sprint")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                if let summary = state.summary {
                    ToolbarItem(placement: .principal) {
                        VStack(spacing: 0) {
                            Text(summary.milestone.name).font(.headline).lineLimit(1)
                            Text("\(summary.timing) · \(Int(summary.progress * 100))% done").font(.caption2).foregroundStyle(.secondary)
                        }
                    }
                }
                if project.can(permission: "add_task") {
                    ToolbarItem(placement: .topBarTrailing) {
                        Button { creatingTask = true } label: { Image(systemName: "plus") }.accessibilityLabel("New task")
                    }
                }
            }
            .sheet(isPresented: $creatingTask, onDismiss: store.refresh) {
                NewItemView(taiga: taiga, project: project, type: .task, milestoneId: milestoneId, userStoryId: nil)
            }
            .errorAlert(state.load == .failed ? nil : state.error, dismiss: store.dismissError)
        }
    }

    private func taskBoard(store: TaskboardStore, state: TaskboardState) -> some View {
        let stories = Dictionary(uniqueKeysWithValues: (state.milestone?.userStories ?? []).map { ($0.id, $0) })
        let allTasks = state.columns.flatMap(\.tasks)
        return ColumnBoard(
            columns: state.columns.map { .init(status: $0.status, items: $0.tasks, totalCount: $0.tasks.count, overLimit: false) },
            canAdd: project.can(permission: "add_task"),
            isAdding: state.isAdding,
            addLabel: "Add task",
            onAdd: { store.quickAdd(subject: $0, statusId: $1.id, storyId: nil) },
            onDrop: { id, status in
                if let task = allTasks.first(where: { $0.id == id }) { store.move(task: task, toStatusId: status.id) }
            }
        ) { task in
            NavigationLink(value: Route.item(project: project, type: .task, id: task.id)) {
                BoardCard(item: task, project: project, parentLabel: task.userStory.flatMap { stories[$0.int64Value] }.map { "#\($0.ref) \($0.subject)" })
            }
            .buttonStyle(.plain)
            .draggable(String(task.id))
            .contextMenu {
                if project.can(permission: "modify_task") {
                    Section("Move to") {
                        ForEach(state.statuses.filter { $0.id != task.status_?.int64Value }, id: \.id) { status in
                            Button(status.name) { store.move(task: task, toStatusId: status.id) }
                        }
                    }
                }
            }
        }
        .refreshable { store.refresh() }
    }

    private func storiesList(store: TaskboardStore, state: TaskboardState) -> some View {
        List {
            ForEach(state.rows, id: \.self) { row in
                let tasks = state.statuses.flatMap { row.cells[KotlinLong(value: $0.id)] ?? [] }
                CollapsibleSection(
                    title: row.story.map { "#\($0.ref) \($0.subject)" } ?? "Tasks without a story",
                    color: row.story?.statusExtraInfo?.color,
                    count: "\(row.closedTasks)/\(row.totalTasks)",
                    subtitle: row.story.map { story in
                        [story.statusExtraInfo?.name, story.totalPoints.map { "\(Format.points($0)) pts" }].compactMap { $0 }.joined(separator: " · ")
                    }
                ) {
                    if row.totalTasks > 0 { ProgressView(value: row.progress) }
                    if let story = row.story {
                        NavigationLink("Open story", value: Route.item(project: project, type: .userstory, id: story.id))
                    }
                    ForEach(tasks, id: \.id) { task in
                        NavigationLink(value: Route.item(project: project, type: .task, id: task.id)) {
                            WorkItemRow(item: task, project: project)
                        }
                        .swipeActions(edge: .leading) {
                            if project.can(permission: "modify_task"), let next = nextStatus(after: task, in: state.statuses) {
                                Button(next.name) { store.move(task: task, toStatusId: next.id) }.tint(Color(taigaHex: next.color) ?? .accentColor)
                            }
                        }
                    }
                    if project.can(permission: "add_task"), let first = state.statuses.first {
                        QuickAddRow(label: "Add task", isAdding: state.isAdding) {
                            store.quickAdd(subject: $0, statusId: first.id, storyId: row.story.map { KotlinLong(value: $0.id) })
                        }
                    }
                }
            }
            if state.rows.isEmpty {
                ContentUnavailableView("No stories in this sprint", systemImage: "tray")
            }
        }
        .listStyle(.insetGrouped)
        .refreshable { store.refresh() }
    }

    private func nextStatus(after task: TaigaTask, in statuses: [Shared.Status]) -> Shared.Status? {
        guard let index = statuses.firstIndex(where: { $0.id == task.status_?.int64Value }), index + 1 < statuses.count else { return nil }
        return statuses[index + 1]
    }
}

private struct SprintInsights: View {
    let summary: SprintSummary?
    let stats: MilestoneStats?

    var body: some View {
        ScrollView {
            VStack(spacing: 12) {
                if let summary {
                    LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 12) {
                        tile("\(Int(summary.progress * 100))%", "complete")
                        tile(summary.timing.isEmpty ? "–" : summary.timing, "timing")
                        tile("\(Format.points(summary.closedPoints)) / \(Format.points(summary.points))", "points closed")
                        tile("\(summary.closedStoryCount) / \(summary.storyCount)", "stories closed")
                        if let stats {
                            tile("\(stats.completedTasks) / \(stats.totalTasks)", "tasks closed")
                            tile("\(stats.iocaineDoses)", "iocaine doses")
                        }
                    }
                }
                if let stats {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Burndown").font(.headline)
                        if stats.days.count < 2 || stats.maxPoints <= 0 {
                            Text("Not enough data yet. Estimate the stories in this sprint to see a burndown.")
                                .font(.subheadline).foregroundStyle(.secondary)
                        } else {
                            BurndownChart(stats: stats).frame(height: 240)
                        }
                    }
                    .padding()
                    .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 16))
                } else {
                    Text("The server didn't provide sprint statistics.").foregroundStyle(.secondary)
                }
            }
            .padding()
        }
        .background(Color(.systemGroupedBackground))
    }

    private func tile(_ value: String, _ label: String) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(value).font(.title3.weight(.semibold)).lineLimit(2).minimumScaleFactor(0.7)
            Text(label).font(.caption).foregroundStyle(.secondary)
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding(14)
        .background(Color(.secondarySystemGroupedBackground), in: RoundedRectangle(cornerRadius: 12))
    }
}

/// Remaining points against the ideal line (Swift Charts). Remaining stops at today.
private struct BurndownChart: View {
    let stats: MilestoneStats

    private struct Point: Identifiable {
        let date: Date
        let value: Double
        let series: String
        var id: String { "\(series)\(date.timeIntervalSince1970)" }
    }

    var body: some View {
        let today = Date()
        let points: [Point] = stats.days.flatMap { day -> [Point] in
            guard let date = Format.date(day.day) else { return [] }
            var result: [Point] = []
            if let ideal = day.optimalPoints?.doubleValue { result.append(Point(date: date, value: ideal, series: "Ideal")) }
            if let open = day.openPoints?.doubleValue, date <= today { result.append(Point(date: date, value: open, series: "Remaining")) }
            return result
        }
        Chart(points) { point in
            LineMark(x: .value("Day", point.date), y: .value("Points", point.value))
                .foregroundStyle(by: .value("Series", point.series))
                .lineStyle(point.series == "Ideal" ? StrokeStyle(lineWidth: 1.5, dash: [5, 4]) : StrokeStyle(lineWidth: 3, lineCap: .round))
                .interpolationMethod(.linear)
        }
        .chartForegroundStyleScale(["Remaining": Color.accentColor, "Ideal": Color.secondary])
        .chartYScale(domain: 0...max(stats.maxPoints, 1))
        .chartYAxisLabel("Points")
    }
}

// MARK: - Issues

/// Issues in the manner of GitHub Mobile: a chip per filter dimension, each its own menu.
struct IssuesView: View {
    let taiga: TaigaApp
    let project: Project

    var body: some View {
        WithStore({ IssuesStore(api: taiga.api(), project: project, myUserId: taiga.accounts.active?.userId ?? 0) }) { store, state in
            List {
                Section {
                    IssueFilterChips(project: project, filters: state.filters, store: store)
                        .listRowInsets(EdgeInsets())
                        .listRowBackground(Color.clear)
                    if let total = state.total {
                        Text("\(total.intValue) issues").font(.footnote).foregroundStyle(.secondary)
                    }
                }
                if state.issues.isEmpty && state.load == .loaded {
                    ContentUnavailableView("No issues", systemImage: "ladybug", description: Text("Nothing matches the current filters."))
                }
                ForEach(state.issues, id: \.id) { issue in
                    NavigationLink(value: Route.item(project: project, type: .issue, id: issue.id)) {
                        IssueRow(issue: issue, project: project)
                    }
                    .onAppear { if issue.id == state.issues.last?.id { store.loadMore() } }
                }
                if state.loadingMore { ProgressView().frame(maxWidth: .infinity) }
            }
            .listStyle(.plain)
            .overlay {
                if state.load == .loading && state.issues.isEmpty { ProgressView() }
                if state.load == .failed && state.issues.isEmpty {
                    ContentUnavailableView {
                        Label("Couldn't load issues", systemImage: "wifi.exclamationmark")
                    } description: { Text(state.error ?? "") } actions: { Button("Try again", action: store.refresh) }
                }
            }
            .searchable(text: Binding(get: { state.filters.text }, set: { store.setText(text: $0) }), prompt: "Search issues")
            .refreshable { store.refresh() }
            .errorAlert(state.load == .failed ? nil : state.error, dismiss: store.dismissError)
        }
    }
}

private struct IssueFilterChips: View {
    let project: Project
    let filters: IssueFilters
    let store: IssuesStore

    var body: some View {
        ScrollView(.horizontal, showsIndicators: false) {
            HStack(spacing: 8) {
                Button { store.toggleHideClosed() } label: { chipLabel(filters.hideClosed ? "Open" : "Open & closed", selected: filters.hideClosed) }
                    .buttonStyle(.plain)
                Button { store.toggleAssignedToMe() } label: { chipLabel("Assigned to me", selected: filters.assignedToMe) }
                    .buttonStyle(.plain)
                dimension("Status", project.issueStatuses.map { ($0.id, $0.name) }, filters.statusIds, store.toggleStatus(id:))
                dimension("Type", project.issueTypes.map { ($0.id, $0.name) }, filters.typeIds, store.toggleType(id:))
                dimension("Priority", project.priorities.map { ($0.id, $0.name) }, filters.priorityIds, store.togglePriority(id:))
                dimension("Severity", project.severities.map { ($0.id, $0.name) }, filters.severityIds, store.toggleSeverity(id:))
                Menu {
                    Picker("Sort by", selection: Binding(get: { filters.order }, set: { store.setOrder(order: $0) })) {
                        ForEach(IssueOrder.entries, id: \.self) { Text($0.label).tag($0) }
                    }
                } label: {
                    chipLabel("Sort: \(filters.order.label)", selected: false, icon: "arrow.up.arrow.down", menu: true)
                }
                if filters.activeCount > 0 {
                    Button("Clear", action: store.resetFilters).font(.subheadline)
                }
            }
            .padding(.horizontal)
            .padding(.vertical, 6)
        }
    }

    private func dimension(_ title: String, _ options: [(Int64, String)], _ selected: Set<KotlinLong>, _ toggle: @escaping (Int64) -> Void) -> some View {
        Menu {
            ForEach(options, id: \.0) { id, name in
                Toggle(name, isOn: Binding(get: { selected.contains(KotlinLong(value: id)) }, set: { _ in toggle(id) }))
            }
        } label: {
            chipLabel(selected.isEmpty ? title : "\(title) (\(selected.count))", selected: !selected.isEmpty, menu: true)
        }
    }
}

/// GitHub Mobile's issue row: state icon, title, "#12 · Status · 3h ago · by X", labels.
private struct IssueRow: View {
    let issue: Issue
    let project: Project

    var body: some View {
        HStack(alignment: .top, spacing: 12) {
            StateIcon(item: issue, size: 17).padding(.top, 2)
            VStack(alignment: .leading, spacing: 4) {
                Text(issue.subject).font(.body.weight(.medium)).lineLimit(2)
                Text(meta).font(.caption).foregroundStyle(.secondary).lineLimit(1)
                let labels = itemLabels(issue, project)
                if !labels.isEmpty {
                    FlowLayout(spacing: 4) {
                        ForEach(Array(labels.enumerated()), id: \.offset) { _, label in LabelChip(name: label.0, hex: label.1) }
                    }
                }
            }
            Spacer(minLength: 0)
            VStack(alignment: .trailing, spacing: 6) {
                if let assignee = issue.assignedToExtraInfo { AvatarView(name: assignee.displayName, photo: assignee.photo, size: 24) }
                if issue.totalComments > 0 {
                    Label("\(issue.totalComments)", systemImage: "bubble.left").font(.caption2).foregroundStyle(.secondary)
                }
            }
        }
        .padding(.vertical, 2)
    }

    private var meta: String {
        var parts = ["#\(issue.ref)"]
        if let status = issue.statusExtraInfo?.name { parts.append(status) }
        parts.append(Format.relative(issue.modifiedDate))
        if let owner = issue.ownerExtraInfo?.displayName { parts.append("by \(owner)") }
        return parts.joined(separator: " · ")
    }
}

extension IssueOrder {
    var label: String {
        switch self {
        case .newest: "Newest"
        case .recentlymodified: "Recently updated"
        case .priority: "Priority"
        case .severity: "Severity"
        case .status: "Status"
        default: "Title"
        }
    }
}
