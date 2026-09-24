import Observation
import Shared
import SwiftUI

/// Mirrors a shared Kotlin `Store`'s state into SwiftUI's observation system and closes the
/// store when the model goes away. Kotlin delivers every state on the main thread.
@MainActor
@Observable
final class StoreModel<St: Store<S>, S: AnyObject> {
    let store: St
    private(set) var state: S
    @ObservationIgnored private var subscription: Subscription?

    init(_ store: St) {
        self.store = store
        self.state = store.current
        subscription = store.watch { [weak self] newState in
            MainActor.assumeIsolated { self?.state = newState }
        }
    }

    deinit {
        subscription?.cancel()
        store.close()
    }
}

/// Creates a store once per view identity (not on every view init, which SwiftUI does often)
/// and renders `content` with it and its latest state.
struct WithStore<St: Store<S>, S: AnyObject, Content: View>: View {
    let make: () -> St
    @ViewBuilder let content: (St, S) -> Content
    @State private var model: StoreModel<St, S>?

    init(_ make: @escaping () -> St, @ViewBuilder content: @escaping (St, S) -> Content) {
        self.make = make
        self.content = content
    }

    var body: some View {
        ZStack {
            if let model {
                content(model.store, model.state)
            } else {
                Color.clear
            }
        }
        .onAppear {
            if model == nil { model = StoreModel(make()) }
        }
    }
}
