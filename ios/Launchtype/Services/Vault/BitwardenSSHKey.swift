import Foundation

/// The SSH key half of a Bitwarden item. The fingerprint is left behind: it
/// can be worked out from the public key and is not something to paste.
struct BitwardenSSHKey: Decodable, Equatable, Sendable {
    var privateKey: String?
    var publicKey: String?

    init(privateKey: String? = nil, publicKey: String? = nil) {
        self.privateKey = privateKey
        self.publicKey = publicKey
    }
}
