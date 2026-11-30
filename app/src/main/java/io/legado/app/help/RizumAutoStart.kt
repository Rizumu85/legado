package io.legado.app.help

import android.app.Activity
import android.app.Application
import android.os.Bundle
import io.legado.app.service.McpService
import io.legado.app.service.WebService
import io.legado.app.utils.getPrefBoolean

/**
 * Rizum: the Web and MCP services start with the app when their 「随应用启动」 switches are on (LegadoTeam/legado#1462),
 * so they come back after the process was killed. Done when the first activity comes to the front, since Android
 * does not let a background process start them; once per process, so stopping a service by hand lasts until the next
 * start.
 */
object RizumAutoStart : Application.ActivityLifecycleCallbacks {

    const val WEB = "rizumWebAutoStart"
    const val MCP = "rizumMcpAutoStart"

    private var done = false

    override fun onActivityResumed(activity: Activity) {
        if (done) return
        done = true
        if (activity.getPrefBoolean(WEB) && !WebService.isRun) WebService.start(activity)
        if (activity.getPrefBoolean(MCP) && !McpService.isRun) McpService.start(activity)
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityStarted(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivityStopped(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}
