import Shared
import SwiftUI

struct LoginView: View {
    let taiga: TaigaApp
    let isAddingAccount: Bool
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        WithStore({ taiga.loginStore() }) { store, state in
            LoginForm(store: store, state: state, isAddingAccount: isAddingAccount)
                .onChange(of: state.signedIn) { _, signedIn in
                    if signedIn && isAddingAccount { dismiss() }
                }
        }
        .navigationTitle(isAddingAccount ? "Add account" : "Larch")
    }
}

private struct LoginForm: View {
    let store: LoginStore
    let state: LoginState
    let isAddingAccount: Bool
    @FocusState private var focus: Field?

    enum Field { case server, username, password }

    var body: some View {
        form
            .fullScreenCover(item: Binding(get: { state.webLogin.map(IdentifiedWebLogin.init) }, set: { if $0 == nil { store.cancelWebLogin() } })) { item in
                WebLoginView(request: item.request, store: store)
            }
    }

    private var form: some View {
        Form {
            if !isAddingAccount {
                Section {
                    Text("A client for Taiga. Sign in to taiga.io or to your own Taiga server.")
                        .foregroundStyle(.secondary)
                }
                .listRowBackground(Color.clear)
            }

            Section {
                Picker("Server", selection: Binding(get: { state.server }, set: { store.setServer(choice: $0) })) {
                    Text("taiga.io").tag(ServerChoice.cloud)
                    Text("Self-hosted").tag(ServerChoice.selfhosted)
                }
                .pickerStyle(.segmented)
                .listRowBackground(Color.clear)
                .listRowInsets(EdgeInsets())
            }

            if state.server == .selfhosted {
                Section {
                    HStack {
                        TextField("taiga.example.com", text: Binding(get: { state.serverAddress }, set: { store.setServerAddress(value: $0) }))
                            .keyboardType(.URL)
                            .textContentType(.URL)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                            .focused($focus, equals: .server)
                            .submitLabel(.next)
                            .onSubmit { store.checkServer(); focus = .username }
                        if state.resolvedInstance != nil {
                            Image(systemName: "checkmark.circle.fill").foregroundStyle(.green)
                        } else if state.isWorking {
                            ProgressView()
                        } else if !state.serverAddress.isEmpty {
                            Button("Check", action: store.checkServer).buttonStyle(.borderless)
                        }
                    }
                } header: {
                    Text("Server address")
                } footer: {
                    VStack(alignment: .leading, spacing: 4) {
                        if let instance = state.resolvedInstance {
                            Text("API: \(instance.apiUrl)")
                        } else {
                            Text("The address you open Taiga at in your browser. Its API is discovered automatically.")
                        }
                        if state.serverAddress.lowercased().hasPrefix("http://") {
                            Label("Unencrypted connection — only use on a network you trust.", systemImage: "exclamationmark.triangle")
                                .foregroundStyle(.orange)
                        }
                    }
                }
            }

            if !state.ssoProviders.isEmpty {
                Section {
                    ForEach(state.ssoProviders, id: \.self) { provider in
                        Button {
                            store.startWebLogin(provider: provider)
                        } label: {
                            Label("Continue with \(provider.name)", systemImage: "person.badge.key")
                        }
                        .disabled(!state.canUseWebLogin)
                    }
                } header: {
                    Text("Single sign-on")
                }
            }

            Section {
                TextField(state.usernameLabel, text: Binding(get: { state.username }, set: { store.setUsername(value: $0) }))
                    .textContentType(.username)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .focused($focus, equals: .username)
                    .submitLabel(.next)
                    .onSubmit { focus = .password }
                SecureField("Password", text: Binding(get: { state.password }, set: { store.setPassword(value: $0) }))
                    .textContentType(.password)
                    .focused($focus, equals: .password)
                    .submitLabel(.go)
                    .onSubmit { store.signIn() }
            } header: {
                if !state.ssoProviders.isEmpty { Text(state.instance?.isLdap == true ? "LDAP" : "Password") }
            }

            if let error = state.error {
                Section {
                    Label(error, systemImage: "exclamationmark.circle").foregroundStyle(.red)
                }
            }

            Section {
                Button {
                    store.signIn()
                } label: {
                    HStack {
                        Spacer()
                        if state.isWorking { ProgressView() } else { Text("Sign in").bold() }
                        Spacer()
                    }
                }
                .disabled(!state.canSubmit)
            }

            if let instance = state.instance {
                Section {
                    Button("Other sign-in options") { store.startWebLogin(provider: nil) }
                        .disabled(!state.canUseWebLogin)
                } footer: {
                    Text("Opens \(instance.displayHost)'s own sign-in page (single sign-on, SAML …). Any method it offers works here.")
                }
            } else if state.server == .selfhosted {
                Section {} footer: { Text("Check the server address to see its single sign-on options.") }
            }

            Section {} footer: {
                Text("Larch is an independent, open-source client. It is not affiliated with or endorsed by Taiga Agile, LLC.")
            }
        }
    }
}

private struct IdentifiedWebLogin: Identifiable {
    let request: WebLoginRequest
    var id: String { request.url }
}
