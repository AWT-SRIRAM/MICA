package app.mica

/**
 * Deterministic tab back-stack and default-page double-back exit reducer.
 */
object TabBackNavigator {
    const val DEFAULT_TAB = "Folders"
    const val EXIT_WINDOW_MS = 2000L
    const val MAX_HISTORY_SIZE = 10

    sealed interface BackAction {
        data class SwitchTab(val targetTab: String) : BackAction
        object ShowExitPrompt : BackAction
        object ExitApp : BackAction
    }

    fun recordTabSwitch(
        currentTab: String,
        targetTab: String,
        tabHistory: MutableList<String>,
        addHistory: Boolean = true,
    ): Long {
        if (currentTab == targetTab) return 0L
        if (targetTab == DEFAULT_TAB) {
            tabHistory.clear()
            return 0L
        }
        if (addHistory) {
            tabHistory.removeAll { it == currentTab || it == targetTab }
            tabHistory.add(currentTab)
            while (tabHistory.size > MAX_HISTORY_SIZE) {
                tabHistory.removeAt(0)
            }
        }
        return 0L
    }

    fun resolveRootBackAction(
        currentTab: String,
        tabHistory: MutableList<String>,
        lastBackExitPressMs: Long,
        nowMs: Long,
    ): Pair<BackAction, Long> {
        if (currentTab != DEFAULT_TAB) {
            val target = if (tabHistory.isNotEmpty()) {
                tabHistory.removeAt(tabHistory.lastIndex)
            } else {
                DEFAULT_TAB
            }
            if (target == DEFAULT_TAB) {
                tabHistory.clear()
            }
            return BackAction.SwitchTab(target) to 0L
        }
        tabHistory.clear()
        return if (lastBackExitPressMs > 0L && (nowMs - lastBackExitPressMs) in 0L..EXIT_WINDOW_MS) {
            BackAction.ExitApp to 0L
        } else {
            BackAction.ShowExitPrompt to nowMs
        }
    }
}
