import Combine
import Foundation
import Security

// Where the wallet's bytes are kept.
public protocol WalletStorage {
    func load() throws -> Data?
    func save(_ data: Data) throws
    func clear() throws
}

// The wallet in the Keychain, readable after the device's first unlock and never leaving this device (no iCloud
// Keychain, no backup to another device).
public struct KeychainWalletStorage: WalletStorage {
    public let service: String
    public let account: String

    public init(service: String = "com.clodhub.customer-wallet", account: String = "wallet") {
        self.service = service
        self.account = account
    }

    public struct Failure: Error, Equatable {
        public let status: OSStatus
    }

    private var query: [String: Any] {
        [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: service, kSecAttrAccount as String: account,
         kSecUseDataProtectionKeychain as String: true]
    }

    public func load() throws -> Data? {
        var request = query
        request[kSecReturnData as String] = true
        request[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: CFTypeRef?
        let status = SecItemCopyMatching(request as CFDictionary, &result)
        if status == errSecItemNotFound { return nil }
        guard status == errSecSuccess else { throw Failure(status: status) }
        return result as? Data
    }

    public func save(_ data: Data) throws {
        let values: [String: Any] = [kSecValueData as String: data, kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(query as CFDictionary, values as CFDictionary)
        if status == errSecItemNotFound { status = SecItemAdd(query.merging(values) { _, new in new } as CFDictionary, nil) }
        guard status == errSecSuccess else { throw Failure(status: status) }
    }

    public func clear() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Failure(status: status) }
    }
}

// The wallet in memory, for previews and checks.
public final class MemoryWalletStorage: WalletStorage {
    public private(set) var data: Data?

    public init(data: Data? = nil) {
        self.data = data
    }

    public func load() throws -> Data? { data }
    public func save(_ data: Data) throws { self.data = data }
    public func clear() throws { data = nil }
}

// The customer's wallet on this device, observed by SwiftUI views. Bytes that cannot be read count as an empty
// wallet (an import from the server brings the items back).
@MainActor
public final class CustomerWallet: ObservableObject {
    @Published public private(set) var items: [WalletItem]
    private let storage: WalletStorage
    private let keepDays: Int
    private let now: () -> Date

    public init(storage: WalletStorage = KeychainWalletStorage(), keepDays: Int = WalletItems.defaultKeepDays, now: @escaping () -> Date = Date.init) {
        self.storage = storage
        self.keepDays = keepDays
        self.now = now
        items = (try? storage.load()).flatMap { try? WalletItems.decode($0) } ?? []
    }

    // Merges the items in (a new purchase, a refresh, an import from the server) and keeps the result.
    @discardableResult
    public func put(_ incoming: [WalletItem]) throws -> [WalletItem] {
        try replace(WalletItems.merge(items, incoming))
    }

    @discardableResult
    public func remove(kind: WalletItemKind, id: String) throws -> Bool {
        let kept = items.filter { $0.kind != kind || $0.id != id }
        guard kept.count != items.count else { return false }
        try replace(kept)
        return true
    }

    // Removes the items that expired more than keepDays ago.
    @discardableResult
    public func prune() throws -> [WalletItem] {
        try replace(WalletItems.prune(items, now: now(), keepDays: keepDays))
    }

    public func clear() throws {
        try storage.clear()
        items = []
    }

    @discardableResult
    private func replace(_ next: [WalletItem]) throws -> [WalletItem] {
        if next != items {
            try storage.save(try WalletItems.encode(next))
            items = next
        }
        return items
    }
}
