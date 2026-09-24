import Shared
import SwiftUI

@main
struct LarchApp: App {
    /// The shared Kotlin entry point; created once for the app's lifetime.
    private let taiga = TaigaApp(secureStore: KeychainStore())

    var body: some Scene {
        WindowGroup {
            #if DEBUG
            if let demo = DemoMode.projectId {
                DemoRoot(taiga: DemoMode.app, projectId: demo)
            } else {
                RootView(taiga: taiga)
            }
            #else
            RootView(taiga: taiga)
            #endif
        }
    }
}

/// Everything below the login gate is scoped to one account; switching accounts rebuilds it.
struct RootView: View {
    let taiga: TaigaApp

    var body: some View {
        WithStore({ taiga.sessionStore() }) { session, state in
            Group {
                if let account = state.active {
                    MainView(taiga: taiga, session: session, sessionState: state)
                        .id(account.id)
                } else {
                    NavigationStack { LoginView(taiga: taiga, isAddingAccount: false) }
                }
            }
            .alert(
                "Session expired",
                isPresented: Binding(get: { state.expiredAccount != nil }, set: { _ in }),
                presenting: state.expiredAccount
            ) { _ in
                Button("Sign in") { session.acknowledgeExpired() }
            } message: { account in
                Text("Your session for \(account.username) on \(account.instance.displayHost) has expired. Please sign in again.")
            }
        }
    }
}

/// Navigation destinations inside an account.
enum Route: Hashable {
    case project(Int64)
    case item(project: Project, type: ItemType, id: Int64)
    case sprint(project: Project, milestoneId: Int64)
    case wiki(project: Project, slug: String)
    case search(project: Project)
}

struct MainView: View {
    let taiga: TaigaApp
    let session: SessionStore
    let sessionState: SessionState
    @State private var path: [Route] = []

    var body: some View {
        NavigationStack(path: $path) {
            ProjectsView(taiga: taiga, session: session, sessionState: sessionState)
                .navigationDestination(for: Route.self) { route in
                    switch route {
                    case .project(let id):
                        ProjectView(taiga: taiga, projectId: id)
                    case .item(let project, let type, let id):
                        ItemDetailView(taiga: taiga, project: project, type: type, itemId: id)
                    case .sprint(let project, let milestoneId):
                        SprintView(taiga: taiga, project: project, milestoneId: milestoneId)
                    case .wiki(let project, let slug):
                        WikiPageView(taiga: taiga, project: project, slug: slug)
                    case .search(let project):
                        SearchView(taiga: taiga, project: project)
                    }
                }
        }
    }
}
