package com.oriolgomez.launchtype.commands

/**
 * Recognizing "this command's path is a web browser": the ported browser
 * placeholder and executable tables from the desktop `portable.rs`. Only a
 * browser path may treat a bare `gmail.com` argument as a website.
 */
object BrowserPaths {
    /** Browser placeholder names, `{{browser}}` being the OS default handler. */
    val placeholders = setOf("browser", "chrome", "firefox", "edge", "brave", "vivaldi", "opera", "safari")

    /** Executable/app names that identify a browser, matched on the path's
     * file name so an unusual install location still counts. */
    private val executables = setOf(
        "chrome.exe", "google chrome", "google chrome.app",
        "firefox.exe", "firefox", "firefox.app",
        "msedge.exe", "microsoft edge", "microsoft edge.app",
        "brave.exe", "brave browser", "brave browser.app",
        "vivaldi.exe", "vivaldi", "vivaldi.app",
        "opera.exe", "opera", "opera.app",
        "safari", "safari.app",
    )

    fun isBrowserPath(path: String): Boolean {
        val lowered = path.lowercase()
        for (name in placeholders) {
            if (lowered.contains("{{$name}}")) {
                return true
            }
        }
        val fileName = lowered
            .split('\\', '/')
            .lastOrNull { it.isNotEmpty() }
            ?.trim()
            ?: ""
        if (fileName in executables) {
            return true
        }
        // Opera's launcher.exe only counts inside an Opera folder; the name is
        // far too generic to claim on its own.
        return fileName == "launcher.exe" && lowered.contains("opera")
    }
}
