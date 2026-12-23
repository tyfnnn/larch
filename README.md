<img src="design/icon-512.png" width="96" alt="Larch icon">

# Larch – a client for Taiga

Larch is a pair of native mobile clients for [Taiga](https://taiga.io) on Android (Jetpack Compose, Material 3) and
iOS (SwiftUI). They share a Kotlin Multiplatform core. Works with Taiga Cloud (taiga.io) and
self-hosted instances, including several accounts on different servers at once.

## Layout

| Module | What it is |
|---|---|
| `shared/` | KMP core: API client, models, session/accounts, and the screen state "stores" both UIs render |
| `androidApp/` | Compose app (Material You, type-safe navigation) |
| `iosApp/` | SwiftUI app, generated with XcodeGen from `project.yml` |

Shared code has no UI. Each app is 100% native UI that renders `Store.state` and calls store methods:
Android via `collectAsStateWithLifecycle`, iOS via `StoreModel` / `WithStore` (`Store.watch`).

## Building

```sh
./gradlew :shared:jvmTest              # unit tests (fixtures, HTTP, stores)
./gradlew :androidApp:assembleDebug    # Android APK
cd iosApp && xcodegen generate && open Larch.xcodeproj   # iOS (build script compiles the framework)
```

Optional live check, read-only against public projects on Taiga Cloud (or your own server):

```sh
TAIGA_LIVE=1 ./gradlew :shared:jvmTest --tests '*LiveApiTest*'
TAIGA_LIVE=1 TAIGA_LIVE_URL=https://taiga.example.com ./gradlew :shared:jvmTest --tests '*LiveApiTest*'
```

## How it stays aligned with the API

- Models mirror the serializers in [taiga-back](https://github.com/taigaio/taiga-back) field by field
  (`model/*.kt` names the serializer each one comes from). Every field has a default and unknown keys
  are ignored, so older and newer backends both decode.
- `ModelDecodingTest` decodes the real responses recorded in `taiga-doc` (`Fixtures.kt`). `LiveApiTest`
  walks live projects.
- Auth: `POST /auth` (type `normal`) gives a short-lived access JWT plus a refresh token. A 401 triggers
  exactly one `POST /auth/refresh` shared by all in-flight requests. Rotated refresh tokens are saved.
- Writes are minimal PATCHes carrying the item's `version` (Taiga's optimistic concurrency control).
  A stale version comes back as `VersionConflictException`; the item reloads and the user is told why.
- Comments are PATCHes with `comment`. History, attachments, custom attribute values, watch/vote, and
  `by_ref` use their dedicated endpoints.
- Pagination reads the `x-pagination-*` headers. Small lists send `x-disable-pagination`.
- `Accept-Language` follows the device, so status names come back translated.

### Sign-in methods

What a server offers is read from its front-end's `conf.json` (Taiga Cloud included):

| Method | Detected by | How it completes |
|---|---|---|
| Password | always | `POST /auth` with `type` = `loginFormType` (`normal`, or `ldap` for LDAP plugins) |
| GitHub (taiga-contrib-github-auth) | `gitHubClientId` | in-app browser → code intercepted at `{front}/login` → `POST /auth {type: github}` |
| GitLab (taiga-contrib-gitlab-auth) | `gitLabClientId` + `gitLabUrl` | same, `type: gitlab` with `redirectUri` |
| OpenID Connect (taiga-contrib-openid-auth: Authentik, Keycloak, …) | `openidAuth` | same, `type: openid` with `url` |
| OpenID Connect (taiga-contrib-oidc-auth, backend-driven) | `oidc-auth` plugin / `oidcButtonText` | backend redirects to `{front}/login?auth_token=…&refresh=…` |
| Anything else (SAML, custom plugins) | "Other sign-in options" | the server's own login page; the session is read from the front-end's `localStorage` |

SSO has to run in an embedded web view (`WKWebView` / Android `WebView`), not in the system browser.
The identity providers redirect to the *server's* web address, and only an embedded view can
intercept that. Each sign-in starts with empty cookies and storage. Providers that ban embedded
browsers (notably Google) won't work that way; Taiga has no official Google plugin.

Your identity provider must already allow `{front}/login` as a redirect URI. If Taiga's web login
works, it does.

### Self-hosted servers

Users type the address they open Taiga at in the browser. `InstanceResolver` reads `{front}/conf.json`
(its `api` key may point to another host or path, or be relative), falls back to `{front}/api/v1/`,
and only accepts a candidate that answers `GET locales`. Typing the API URL directly also works.
Plain `http://` is allowed (LAN/VPN setups) with a warning on the login screen.

Tokens are stored in the iOS Keychain (this-device-only) and in AES-GCM with an Android Keystore key.

## Features

The planning screens follow GitHub Mobile and GitHub Projects:

- **Kanban:** swipeable columns with a jump strip, the next column peeking in, and WIP limits.
  Cards show labels, task progress ("2/5"), points, due date, comments and an avatar stack.
  There is an inline "+ Add story" in each column, and a board ⇄ grouped-list toggle.
  Move stories with a long-press sheet (Android) or drag-and-drop and context menu (iOS).
- **Filter bar** on every board, applied instantly: text/#ref, Mine, Assignee (incl. no assignee),
  Labels, Blocked.
- **Scrum:** a current-sprint hero card (time left, progress), sprints as collapsible groups,
  and the backlog with quick add. Swipe to plan a story into the current sprint or back.
- **Sprint:** a task board, stories with task progress, and Insights (tiles plus a burndown
  from `/milestones/{id}/stats`).
- **Issues:** a filter chip per dimension (status, type, priority, severity, sort), and
  GitHub-style rows with state icon, meta line and labels (`priority: High`).
- Epics with progress, the wiki, project search, full item detail and editing, and creating
  stories, tasks, issues and epics.

### Checking the UI against real data (debug builds only)

Both debug builds can open a public Taiga Cloud project anonymously:

```sh
adb shell am start -n app.larch/app.taigaclient.android.DemoActivity --el project 129529 [--el sprint 186779]
xcrun simctl launch booted app.larch -demoProject 129529 [-demoTab kanban] [-demoSprint 186779 -demoTab insights]
```

## Not (yet) supported

- Real-time updates over `taiga-events` websockets, and push notifications. Screens refresh on pull.
- Offline cache.
- Reordering within a column/backlog (`bulk_update_*_order`). Android Kanban moves items with a
  long-press sheet; iOS supports drag-and-drop and context menus.
- Project administration (creating projects, memberships, statuses).

## License

[Mozilla Public License 2.0](LICENSE), the same license as Taiga itself. The API samples in
`shared/src/commonTest/.../Fixtures.kt` come from [taiga-doc](https://github.com/taigaio/taiga-doc)
(MPL-2.0, © Kaleidos INC).

## Who makes it

Larch is developed by [Vortex Labs](https://vortex-labs.de/).

## Name and trademark

Larch is an independent, open-source client and is not affiliated with or endorsed by
Taiga Agile, LLC. "Taiga" names the platform Larch works with and is never used as its brand
or logo. Store listing texts: [docs/STORE.md](docs/STORE.md). The icon is generated by
`design/make_icon.py`.
