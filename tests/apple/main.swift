import Combine
import Foundation

// Runs the shared fixtures (tests/fixtures/wallet.json) against the Swift merge and prune, then CustomerWallet over a
// memory storage. The Keychain storage is compiled here but not run: the Keychain needs a signed application. Run from
// the package root.
func check(_ condition: Bool, _ message: String) {
    if !condition { FileHandle.standardError.write(Data("FAILED: \(message)\n".utf8)); exit(1) }
}

let instants = ISO8601DateFormatter()
instants.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
func instant(_ value: Any?) -> Date? { (value as? String).map { instants.date(from: $0)! } }
func items(_ value: Any?) -> [WalletItem] {
    (value as! [[String: Any]]).map {
        WalletItem(kind: WalletItemKind(rawValue: $0["kind"] as! String)!, id: $0["id"] as! String, secret: $0["secret"] as! String,
                   snapshot: $0["snapshot"] as? String, refreshedAt: instant($0["refreshedAt"]), expiresAt: instant($0["expiresAt"]))
    }
}

let fixture = try JSONSerialization.jsonObject(with: Data(contentsOf: URL(fileURLWithPath: "tests/fixtures/wallet.json"))) as! [String: Any]
check(fixture["kinds"] as! [String] == WalletItemKind.allCases.map(\.rawValue), "kinds in their order")
var assertions = 1
for item in fixture["merges"] as! [[String: Any]] {
    let merged = WalletItems.merge(items(item["current"]), items(item["incoming"]))
    check(merged == items(item["merged"]), "\(item["name"]!): \(merged.map { "\($0.kind) \($0.id) \($0.secret)" })")
    assertions += 1
}
for item in fixture["prunes"] as! [[String: Any]] {
    let kept = WalletItems.prune(items(item["items"]), now: instant(item["now"])!, keepDays: item["keepDays"] as! Int)
    check(kept == items(item["kept"]), "\(item["name"]!): \(kept.map(\.id))")
    assertions += 1
}

@MainActor
func walletChecks() throws -> Int {
    let storage = MemoryWalletStorage()
    var now = instant("2027-02-20T10:00:00.000Z")!
    let wallet = CustomerWallet(storage: storage, keepDays: 30, now: { now })
    var published = 0
    let watching = wallet.objectWillChange.sink { published += 1 }
    check(wallet.items.isEmpty, "a new wallet is empty")
    let booking = WalletItem(kind: .booking, id: "6a1f00000000000000000003", secret: "cancel-0001",
                             snapshot: #"{"status":"confirmed"}"#, refreshedAt: instant("2027-02-20T10:00:00.000Z"), expiresAt: instant("2027-03-01T09:00:00.000Z"))
    let card = WalletItem(kind: .giftCard, id: "G4HR-2Y8S-4S5K", secret: "G4HR-2Y8S-4S5K", snapshot: nil)
    try wallet.put([card, booking])
    check(wallet.items == [booking, card] && published == 1, "put merges, keeps the order and tells SwiftUI")
    try wallet.put([card])
    check(published == 1, "an unchanged wallet is not saved or published again")
    check(CustomerWallet(storage: storage).items == [booking, card], "the wallet survives a restart, instants to the millisecond")
    check(try wallet.remove(kind: .giftCard, id: "G4HR-2Y8S-4S5K") && wallet.items == [booking], "remove")
    check(try wallet.remove(kind: .member, id: "G4HR-2Y8S-4S5K") == false, "removing what is not there changes nothing")
    now = instant("2027-03-31T09:00:00.001Z")!
    check(try wallet.prune().isEmpty && wallet.items.isEmpty, "prune after the kept days")
    try wallet.put([booking])
    try wallet.clear()
    check(wallet.items.isEmpty && storage.data == nil, "clear")
    check(CustomerWallet(storage: MemoryWalletStorage(data: Data("not json".utf8))).items.isEmpty, "unreadable bytes are an empty wallet")
    let encoded = try WalletItems.encode([booking])
    check(String(decoding: encoded, as: UTF8.self).contains(#""refreshedAt":"2027-02-20T10:00:00.000Z""#), "instants kept as ISO 8601 text")
    check(try WalletItems.decode(encoded) == [booking], "decode")
    check((try? WalletItems.decode(Data(#"{"format":2,"items":[]}"#.utf8))) == nil, "another format is refused")
    watching.cancel()
    return 12
}
assertions += try MainActor.assumeIsolated { try walletChecks() }
_ = KeychainWalletStorage()
print("customer-wallet Swift checks passed: \(assertions) assertions")
