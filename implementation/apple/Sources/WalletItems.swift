import Foundation

public enum WalletItemKind: String, Codable, CaseIterable, Sendable {
    case booking, giftCard, giftCardPurchase, member
}

// One thing the customer keeps: its secret (a booking's cancel token, a card's code) and the server's last answer
// about it as JSON text, so the wallet knows nothing of the server.
public struct WalletItem: Codable, Equatable, Sendable {
    public var kind: WalletItemKind
    public var id: String
    public var secret: String
    // nil before the first refresh.
    public var snapshot: String?
    public var refreshedAt: Date?
    // When the item stops mattering (a booking's end, a card's expiry or last use); nil keeps it until removed.
    public var expiresAt: Date?

    public init(kind: WalletItemKind, id: String, secret: String, snapshot: String? = nil, refreshedAt: Date? = nil, expiresAt: Date? = nil) {
        precondition(!id.isEmpty, "a wallet item needs an id")
        self.kind = kind
        self.id = id
        self.secret = secret
        self.snapshot = snapshot
        self.refreshedAt = refreshedAt
        self.expiresAt = expiresAt
    }
}

public enum WalletItems {
    public static let defaultKeepDays = 30

    // The items of both lists, one per kind and id, in kind order (booking, giftCard, giftCardPurchase, member) then id
    // order (UTF-16 code units). The later refresh wins (no refresh is the earliest; a tie goes to the later item), but
    // a secret is never replaced by an empty one.
    public static func merge(_ current: [WalletItem], _ incoming: [WalletItem]) -> [WalletItem] {
        var found: [String: WalletItem] = [:]
        for item in current + incoming {
            let key = "\(item.kind.rawValue)\u{0}\(item.id)"
            guard let earlier = found[key] else {
                found[key] = item
                continue
            }
            let laterWins = (item.refreshedAt ?? .distantPast) >= (earlier.refreshedAt ?? .distantPast)
            var winner = laterWins ? item : earlier
            let loser = laterWins ? earlier : item
            if winner.secret.isEmpty { winner.secret = loser.secret }
            found[key] = winner
        }
        let kinds = WalletItemKind.allCases
        return found.values.sorted { a, b in
            a.kind != b.kind ? kinds.firstIndex(of: a.kind)! < kinds.firstIndex(of: b.kind)! : a.id.utf16.lexicographicallyPrecedes(b.id.utf16)
        }
    }

    // The items to keep, in their order: those with no expiry, or that expired at most keepDays before now.
    public static func prune(_ items: [WalletItem], now: Date, keepDays: Int) -> [WalletItem] {
        precondition((0...3650).contains(keepDays), "keepDays is 0 to 3650")
        let limit = now.addingTimeInterval(-Double(keepDays) * 86_400)
        return items.filter { $0.expiresAt.map { $0 >= limit } ?? true }
    }

    private struct Document: Codable {
        var format: Int
        var items: [WalletItem]
    }

    private static let instants = Date.ISO8601FormatStyle(includingFractionalSeconds: true)

    // The kept form: {"format": 1, "items": [...]} with instants as ISO 8601 text.
    public static func encode(_ items: [WalletItem]) throws -> Data {
        let encoder = JSONEncoder()
        encoder.outputFormatting = [.sortedKeys]
        encoder.dateEncodingStrategy = .custom { date, encoder in
            var container = encoder.singleValueContainer()
            try container.encode(date.formatted(instants))
        }
        return try encoder.encode(Document(format: 1, items: items))
    }

    public static func decode(_ data: Data) throws -> [WalletItem] {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom { decoder in
            try Date(try decoder.singleValueContainer().decode(String.self), strategy: instants)
        }
        let document = try decoder.decode(Document.self, from: data)
        guard document.format == 1, document.items.allSatisfy({ !$0.id.isEmpty }) else {
            throw DecodingError.dataCorrupted(.init(codingPath: [], debugDescription: "not a wallet of format 1"))
        }
        return document.items
    }
}
