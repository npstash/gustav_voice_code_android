package io.github.npstash.gustav.voicecode.carprojection

import android.util.Log
import io.github.npstash.gustav.aauto.HostSignaturePolicy
import io.github.npstash.gustav.aauto.ProjectionConfig
import io.github.npstash.gustav.aauto.ProjectionException
import io.github.npstash.gustav.aauto.ProjectionService

private const val TAG: String = "CarProjection"

/** Tells Android Auto which screen to show on the car screen. */
class ProjectionCarService : ProjectionService() {
    override val config: ProjectionConfig = ProjectionConfig(
        screen = ProjectionCarScreen::class.java,
        hostSignaturePolicy = HostSignaturePolicy.verifyRelease(),
    )

    override fun onDestroy() {
        super.onDestroy()
        visibleScreens.clear()
        screenReturn.reset()
    }

    override fun onHostConnectionFailed(error: ProjectionException) {
        Log.e(TAG, "The car screen is not available", error)
    }
}
