import Shared
import SwiftUI

/// Kotlin's `Task` model would shadow Swift Concurrency's `Task`; always refer to it by this name.
typealias TaigaTask = Shared.Task

extension Color {
    /// Taiga colours: `#rgb` or `#rrggbb`.
    init?(taigaHex: String?) {
        guard var hex = taigaHex?.trimmingCharacters(in: .whitespaces), hex.hasPrefix("#") else { return nil }
        hex.removeFirst()
        if hex.count == 3 { hex = hex.map { "\($0)\($0)" }.joined() }
        guard hex.count == 6, let value = UInt32(hex, radix: 16) else { return nil }
        self.init(
            red: Double((value >> 16) & 0xFF) / 255,
            green: Double((value >> 8) & 0xFF) / 255,
            blue: Double(value & 0xFF) / 255
        )
    }
}

extension ItemType {
    var label: String {
        switch self {
        case .epic: "Epic"
        case .userstory: "User story"
        case .task: "Task"
        default: "Issue"
        }
    }

    /// Path segment in the Taiga web front-end.
    var webSegment: String {
        switch self {
        case .epic: "epic"
        case .userstory: "us"
        case .task: "task"
        default: "issue"
        }
    }
}

extension KotlinLong {
    static func from(_ value: Int64?) -> KotlinLong? { value.map { KotlinLong(value: $0) } }
}

enum Format {
    private static let isoFractional: ISO8601DateFormatter = {
        let f = ISO8601DateFormatter()
        f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        return f
    }()
    private static let iso = ISO8601DateFormatter()
    private static let day: DateFormatter = {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd"
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone(identifier: "UTC")
        return f
    }()

    static func timestamp(_ string: String?) -> Date? {
        guard let string else { return nil }
        return isoFractional.date(from: string) ?? iso.date(from: string)
    }

    static func relative(_ string: String?) -> String {
        guard let date = timestamp(string) else { return string ?? "" }
        return date.formatted(.relative(presentation: .named))
    }

    static func date(_ day: String?) -> Date? { day.flatMap { Self.day.date(from: $0) } }

    static func dayString(_ date: Date) -> String { day.string(from: date) }

    static func shortDate(_ string: String?) -> String {
        guard let date = date(string) else { return string ?? "" }
        return date.formatted(date: .abbreviated, time: .omitted)
    }

    static func points(_ value: Double?) -> String {
        guard let value else { return "–" }
        return value.truncatingRemainder(dividingBy: 1) == 0 ? String(Int(value)) : String(value)
    }

    static func points(_ value: KotlinDouble?) -> String { points(value?.doubleValue) }
}

/// A status (or type/priority/severity) as a tinted capsule in the colour Taiga assigns it.
struct StatusPill: View {
    let name: String
    let hex: String?

    var body: some View {
        let color = Color(taigaHex: hex) ?? .secondary
        HStack(spacing: 5) {
            Circle().fill(color).frame(width: 7, height: 7)
            Text(name).lineLimit(1)
        }
        .font(.caption.weight(.medium))
        .padding(.horizontal, 8)
        .padding(.vertical, 3)
        .background(color.opacity(0.16), in: Capsule())
    }
}

struct ColorDot: View {
    let hex: String?
    var size: CGFloat = 10
    var body: some View {
        Circle().fill(Color(taigaHex: hex) ?? .secondary).frame(width: size, height: size)
    }
}

/// User photo, or initials on a tinted circle when there is none.
struct AvatarView: View {
    let name: String
    let photo: String?
    var size: CGFloat = 28

    var body: some View {
        Group {
            if let photo, let url = URL(string: photo) {
                AsyncImage(url: url) { image in
                    image.resizable().scaledToFill()
                } placeholder: {
                    initials
                }
            } else {
                initials
            }
        }
        .frame(width: size, height: size)
        .clipShape(Circle())
        .accessibilityLabel(name)
    }

    private var initials: some View {
        let letters = name.split(whereSeparator: { " ._-".contains($0) }).prefix(2).compactMap(\.first).map(String.init).joined().uppercased()
        return ZStack {
            Circle().fill(Color.accentColor.opacity(0.2))
            Text(letters.isEmpty ? "?" : letters).font(.system(size: size * 0.38, weight: .medium))
        }
    }
}

struct RefLabel: View {
    let ref: Int32
    var body: some View {
        Text(verbatim: "#\(ref)").font(.subheadline.weight(.semibold)).foregroundStyle(.tint).monospacedDigit()
    }
}

/// A loading spinner, an error with retry, or the content.
struct LoadGate<Content: View>: View {
    let load: LoadState
    let error: String?
    let hasContent: Bool
    let retry: () -> Void
    @ViewBuilder let content: () -> Content

    var body: some View {
        if load == .loading && !hasContent {
            ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity)
        } else if load == .failed && !hasContent {
            ContentUnavailableView {
                Label("Couldn't load", systemImage: "wifi.exclamationmark")
            } description: {
                Text(error ?? "Something went wrong.")
            } actions: {
                Button("Try again", action: retry).buttonStyle(.borderedProminent)
            }
        } else {
            content()
        }
    }
}

extension View {
    /// Shows a store's transient error as an alert and clears it when dismissed.
    func errorAlert(_ error: String?, dismiss: @escaping () -> Void) -> some View {
        alert("Something went wrong", isPresented: Binding(get: { error != nil }, set: { if !$0 { dismiss() } })) {
            Button("OK", role: .cancel, action: dismiss)
        } message: {
            Text(error ?? "")
        }
    }
}

/// Renders Taiga Markdown natively. `AttributedString(markdown:)` handles inline syntax and
/// links; paragraphs and lists are preserved as written.
struct MarkdownText: View {
    let markdown: String

    var body: some View {
        let attributed = (try? AttributedString(
            markdown: markdown,
            options: .init(interpretedSyntax: .inlineOnlyPreservingWhitespace, failurePolicy: .returnPartiallyParsedIfPossible)
        )) ?? AttributedString(markdown)
        Text(attributed).textSelection(.enabled)
    }
}
