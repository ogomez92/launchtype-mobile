package com.oriolgomez.launchtype.commands

import com.oriolgomez.launchtype.model.Command
import com.oriolgomez.launchtype.vars.QueryTemplate

/**
 * Decides which desktop commands survive on a phone: only those whose
 * arguments resolve to something a URL can open. A phone cannot spawn
 * `xp.exe`, but a `{{firefox}}` command whose argument is a URL, or a bare
 * domain a browser would have resolved, opens fine in the browser.
 */
object CommandUrl {
    /** The URL running [command] would open, or null when the command is not
     * launchable here (and should be hidden from the list). */
    fun launchUrl(command: Command): String? {
        val browser = BrowserPaths.isBrowserPath(command.path)
        val args = command.args ?: ""

        // The whole trimmed argument string first: a URL may itself contain a
        // comma, which the segment split below would cut in half.
        val candidates = ArrayList<String>()
        candidates.add(unquote(args.trim()))
        candidates.addAll(argSegments(args))

        for (candidate in candidates) {
            if (candidate.isEmpty()) {
                continue
            }
            if (looksLikeUrl(candidate)) {
                return candidate
            }
            // Only a browser may assume a bare `gmail.com` is a website; for
            // any other target that rewrite would break a file argument.
            if (browser && looksLikeBareDomain(candidate)) {
                return "https://$candidate"
            }
        }
        return null
    }

    /** How many `{{query}}` answers [command] needs before it can open (path
     * first, then arguments). 0 means it opens as it stands. */
    fun queryCount(command: Command): Int = QueryTemplate.count(command.path, command.args ?: "")

    /** The URL [command] opens once its `{{query}}` placeholders are filled
     * with [answers] in order (percent-encoded where they land inside a URL),
     * or null when the command is not launchable here. With no `{{query}}`
     * this is exactly [launchUrl] of the command. */
    fun launchUrl(command: Command, answers: List<String>): String? {
        val (path, args) = QueryTemplate.fill(command.path, command.args ?: "", answers)
        return launchUrl(command.copy(path = path, args = command.args?.let { args }))
    }

    /** Whether [value] starts with a URL scheme (`https://`, `steam://`,
     * `mailto:`). Exact port of the desktop `looks_like_url`: a drive letter
     * (`D:\...`) is not a scheme. */
    fun looksLikeUrl(value: String): Boolean {
        val colon = value.indexOf(':')
        if (colon <= 1) {
            return false
        }
        return value.substring(0, colon).all { character ->
            character.code < 128 && (character.isLetterOrDigit() || character == '+' || character == '-' || character == '.')
        }
    }

    /** Whether [value] reads like an address-bar domain (`gmail.com`,
     * `calendar.google.com/foo`) rather than a flag, a path, or a template. */
    fun looksLikeBareDomain(value: String): Boolean {
        if (value.isEmpty() || value.startsWith("-") || value.startsWith("/") ||
            !value.contains('.') || value.contains(':')
        ) {
            return false
        }
        return value.none { character ->
            character.isWhitespace() || character == '\\' || character == '{' || character == '"'
        }
    }

    /** The individual arguments of a comma-separated argument string, unquoted
     * and trimmed: the same split the desktop runner performs. */
    fun argSegments(args: String): List<String> {
        if (args.trim().isEmpty()) {
            return emptyList()
        }
        return args.split(',').map { unquote(it.trim()) }
    }

    private fun unquote(value: String): String {
        val trimmed = value.trim()
        if (trimmed.length >= 2 && trimmed.startsWith("\"") && trimmed.endsWith("\"")) {
            return trimmed.substring(1, trimmed.length - 1)
        }
        return trimmed
    }
}
