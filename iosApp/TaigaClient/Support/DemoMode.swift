#if DEBUG
import Shared
import SwiftUI

/// Debug builds only: browse a public Taiga Cloud project anonymously, to check the UI against
/// real data without an account.
/// `xcrun simctl launch <device> app.taigaclient -demoProject 129529 [-demoTab kanban] [-demoSprint 186779]`
enum DemoMode {
    static var projectId: Int64? {
        let id = UserDefaults.standard.integer(forKey: "demoProject")
        return id == 0 ? nil : Int64(id)
    }
    static var sprintId: Int64? {
        let id = UserDefaults.standard.integer(forKey: "demoSprint")
        return id == 0 ? nil : Int64(id)
    }
    static var tab: String? { UserDefaults.standard.string(forKey: "demoTab") }

    /// An anonymous session on Taiga Cloud, kept in memory only.
    static let app = TaigaApp(secureStore: MemoryStore())

    private final class MemoryStore: NSObject, SecureStore {
        private var values: [String: String] = [
            "taiga.accounts.v1": #"[{"instance":{"api_url":"https://api.taiga.io/api/v1/","web_url":"https://tree.taiga.io/"},"user_id":0,"username":"anonymous","display_name":"Anonymous","auth_token":""}]"#,
            "taiga.activeAccount.v1": "https://api.taiga.io/api/v1/#0",
        ]
        func read(key: String) -> String? { values[key] }
        func write(key: String, value: String?) { values[key] = value }
    }
}

struct DemoRoot: View {
    let taiga: TaigaApp
    let projectId: Int64
    @State private var path: [Route] = []

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                if let sprint = DemoMode.sprintId {
                    WithStore({ ProjectStore(api: taiga.api(), projectId: projectId) }) { _, state in
                        if let project = state.project { SprintView(taiga: taiga, project: project, milestoneId: sprint) } else { ProgressView() }
                    }
                } else {
                    ProjectView(taiga: taiga, projectId: projectId)
                }
            }
            .navigationDestination(for: Route.self) { route in
                switch route {
                case .project(let id): ProjectView(taiga: taiga, projectId: id)
                case .item(let project, let type, let id): ItemDetailView(taiga: taiga, project: project, type: type, itemId: id)
                case .sprint(let project, let milestoneId): SprintView(taiga: taiga, project: project, milestoneId: milestoneId)
                case .wiki(let project, let slug): WikiPageView(taiga: taiga, project: project, slug: slug)
                case .search(let project): SearchView(taiga: taiga, project: project)
                }
            }
        }
    }
}
#endif
