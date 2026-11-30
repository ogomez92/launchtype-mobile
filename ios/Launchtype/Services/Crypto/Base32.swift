import Foundation

/// RFC 4648 base32, the spelling authenticator seeds are handed out in.
///
/// Decoding only: the app never has to show a seed back in this form, it only
/// has to read the one a site or a Bitwarden export gave it.
enum Base32 {
    /// Decode `input`, forgiving the things people paste: lowercase, the
    /// spaces and dashes authenticator apps put in for readability, and `=`
    /// padding.
    ///
    /// Returns nil when a character outside the base32 alphabet turns up. An
    /// input with nothing in it decodes to no bytes rather than to nil, so the
    /// caller can tell "empty" from "not base32".
    static func decode(_ input: String) -> [UInt8]? {
        var output: [UInt8] = []
        output.reserveCapacity(input.utf8.count * 5 / 8 + 1)
        var buffer: UInt32 = 0
        var bits: UInt32 = 0

        // Scalars rather than characters, so that a combining mark cannot
        // hide the letter in front of it from the alphabet check.
        for scalar in input.unicodeScalars {
            if scalar == "=" || scalar == "-" || scalar.properties.isWhitespace {
                continue
            }
            let value: UInt32
            switch scalar {
            case "A"..."Z":
                value = scalar.value - 0x41
            case "a"..."z":
                value = scalar.value - 0x61
            case "2"..."7":
                value = scalar.value - 0x32 + 26
            default:
                Zeroize.wipe(&output)
                return nil
            }
            buffer = (buffer << 5) | value
            bits += 5
            if bits >= 8 {
                bits -= 8
                output.append(UInt8(truncatingIfNeeded: buffer >> bits))
            }
        }
        return output
    }
}
