package io.github.npstash.gustav.voicecode.carprojection

import com.google.android.apps.auto.sdk.CarActivity
import com.google.android.apps.auto.sdk.CarActivityService

/** Tells Android Auto which activity to show on the car screen. */
class ProjectionCarService : CarActivityService() {
    override fun getCarActivity(): Class<out CarActivity> = ProjectionCarActivity::class.java
}
