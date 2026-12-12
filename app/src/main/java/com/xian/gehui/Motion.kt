package com.xian.gehui

import android.provider.Settings
import android.view.View
import android.view.animation.AnimationUtils

/** 入场动效：在系统关闭动画时长时自动降级为静态展示 */
object Motion {
    fun reveal(view: View, animRes: Int) {
        val scale = Settings.Global.getFloat(
            view.context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        if (scale > 0f) {
            view.startAnimation(AnimationUtils.loadAnimation(view.context, animRes))
        }
    }
}
